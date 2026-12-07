#!/usr/bin/env node
"use strict";

/**
 * ExTerm CC-Router (ported from farion1231/cc-switch streaming & transform engine)
 * Zero-dependency local hybrid router for Claude Code on Android Ubuntu ARM64.
 * Supports:
 * - Multi-provider hybrid model routing (prefix-based & single-provider mode)
 * - Native Anthropic Messages passthrough (preserving headers, beta flags, SSE, caching)
 * - Full OpenAI Chat Completions <-> Anthropic Messages bidirectional translation:
 *   * Empty reasoning / reasoning_content guard (prevents fragmented text blocks)
 *   * Inline <think>...</think> stream splitter
 *   * Deferred content_block_stop (hold_block_stops_until_next_event)
 *   * Buffered tool_calls start (waits for both id & name, infinite-whitespace guard)
 *   * Deduplicated & deferred finish_reason / message_delta until [DONE] with full usage
 * - Built-in /health and /admin/test latency endpoints for ExTerm native UI
 */

const http = require("http");
const https = require("https");
const fs = require("fs");
const { URL } = require("url");

const CONFIG_PATH = process.env.EXTERM_ROUTER_CONFIG || "/root/.claude/exterm-router.json";
const HOST = "127.0.0.1";
const PORT = Number(process.env.EXTERM_ROUTER_PORT || 15723);
const START_TIME = Date.now();
const INFINITE_WHITESPACE_THRESHOLD = 500;

function loadConfig() {
  return JSON.parse(fs.readFileSync(CONFIG_PATH, "utf8"));
}

function getRoutes(cfg) {
  return Array.isArray(cfg.routes) ? cfg.routes : [];
}

function resolveRoute(cfg, requestedModel) {
  const routes = getRoutes(cfg);
  const model = typeof requestedModel === "string" ? requestedModel.trim() : "";

  for (const route of routes) {
    if (route.prefix && model.startsWith(route.prefix)) {
      return {
        route,
        upstreamModel: model.slice(route.prefix.length) || route.defaultModel || model,
      };
    }
  }

  // Fallback to active provider or first enabled route
  const active =
    routes.find((r) => r.id && r.id === cfg.activeProviderId) ||
    routes.find((r) => r.enabled !== false) ||
    routes[0];
  return {
    route: active,
    upstreamModel: model || (active && active.defaultModel) || "claude-opus-5.5",
  };
}

function readBody(req) {
  return new Promise((resolve, reject) => {
    const chunks = [];
    req.on("data", (c) => chunks.push(c));
    req.on("end", () => resolve(Buffer.concat(chunks)));
    req.on("error", reject);
  });
}

function makeRequest(targetUrl, method, headers, bodyBuf, timeoutMs = 300000) {
  return new Promise((resolve, reject) => {
    const u = new URL(targetUrl);
    const mod = u.protocol === "https:" ? https : http;
    const req = mod.request(
      {
        protocol: u.protocol,
        hostname: u.hostname,
        port: u.port || (u.protocol === "https:" ? 443 : 80),
        path: u.pathname + u.search,
        method,
        headers,
      },
      (res) => resolve(res)
    );
    req.on("error", reject);
    req.setTimeout(timeoutMs, () => {
      req.destroy(new Error("Upstream request timeout"));
    });
    if (bodyBuf && bodyBuf.length > 0) req.write(bodyBuf);
    req.end();
  });
}

// --- Inline <think>...</think> splitter (ported from cc-switch inline_think.rs) ---
class InlineThinkSplitter {
  constructor() {
    this.state = "start"; // start | in_think | passthrough
    this.buf = "";
    this.closeTag = "</think>";
  }

  push(chunk) {
    if (!chunk) return { thinking: "", text: "" };
    if (this.state === "passthrough") {
      return { thinking: "", text: chunk };
    }
    this.buf += chunk;
    let thinking = "";
    let text = "";

    if (this.state === "start") {
      const trimmedLead = this.buf.replace(/^[\s\r\n]+/, "");
      if (trimmedLead.length === 0) {
        return { thinking: "", text: "" };
      }
      if (trimmedLead.startsWith("<think>")) {
        this.state = "in_think";
        this.closeTag = "</think>";
        this.buf = trimmedLead.slice("<think>".length);
      } else if (trimmedLead.startsWith("<thinking>")) {
        this.state = "in_think";
        this.closeTag = "</thinking>";
        this.buf = trimmedLead.slice("<thinking>".length);
      } else if ("<think>".startsWith(trimmedLead) || "<thinking>".startsWith(trimmedLead)) {
        return { thinking: "", text: "" };
      } else {
        this.state = "passthrough";
        text = this.buf;
        this.buf = "";
        return { thinking, text };
      }
    }

    if (this.state === "in_think") {
      const idx = this.buf.indexOf(this.closeTag);
      if (idx !== -1) {
        thinking += this.buf.slice(0, idx);
        text += this.buf.slice(idx + this.closeTag.length).replace(/^\r?\n+/, "");
        this.buf = "";
        this.state = "passthrough";
      } else {
        const keep = this.closeTag.length - 1;
        if (this.buf.length > keep) {
          thinking += this.buf.slice(0, this.buf.length - keep);
          this.buf = this.buf.slice(this.buf.length - keep);
        }
      }
    }
    return { thinking, text };
  }

  flush() {
    if (!this.buf) return { thinking: "", text: "" };
    const rem = this.buf;
    this.buf = "";
    if (this.state === "in_think") {
      this.state = "passthrough";
      return { thinking: rem, text: "" };
    }
    this.state = "passthrough";
    return { thinking: "", text: rem };
  }
}

// --- Usage conversion (ported from cc-switch streaming.rs) ---
function buildAnthropicUsage(usage) {
  if (!usage || typeof usage !== "object") {
    return { input_tokens: 0, output_tokens: 0 };
  }
  const promptTokens = Number(usage.prompt_tokens || 0);
  const completionTokens = Number(usage.completion_tokens || 0);
  const cached =
    Number(usage.cache_read_input_tokens || 0) ||
    Number((usage.prompt_tokens_details && usage.prompt_tokens_details.cached_tokens) || 0) ||
    Number(usage.prompt_cache_hit_tokens || 0);
  const cacheCreation =
    Number(usage.cache_creation_input_tokens || 0) ||
    Number((usage.prompt_tokens_details && usage.prompt_tokens_details.cache_write_tokens) || 0);
  const inputTokens = Math.max(0, promptTokens - cached - cacheCreation);
  const out = { input_tokens: inputTokens, output_tokens: completionTokens };
  if (cached > 0) out.cache_read_input_tokens = cached;
  if (cacheCreation > 0) out.cache_creation_input_tokens = cacheCreation;
  return out;
}

function mapStopReason(reason) {
  if (reason === "tool_calls" || reason === "function_call") return "tool_use";
  if (reason === "length" || reason === "max_tokens") return "max_tokens";
  return "end_turn";
}

function extractTextFromAnthropicContent(content) {
  if (typeof content === "string") return content;
  if (!Array.isArray(content)) return "";
  return content
    .filter((b) => b && b.type === "text" && typeof b.text === "string")
    .map((b) => b.text)
    .join("\n");
}

function extractChatContentSegments(content) {
  if (typeof content === "string") {
    return content.length > 0 ? [{ kind: "text", value: content }] : [];
  }
  if (!Array.isArray(content)) return [];
  const segs = [];
  for (const part of content) {
    if (!part || typeof part !== "object") continue;
    if ((part.type === "thinking" || part.type === "reasoning") && typeof (part.thinking || part.text) === "string") {
      const v = part.thinking || part.text;
      if (v.length > 0) segs.push({ kind: "thinking", value: v });
    } else if (part.type === "text" && typeof part.text === "string" && part.text.length > 0) {
      segs.push({ kind: "text", value: part.text });
    }
  }
  return segs;
}

function convertAnthropicToOpenAI(body, upstreamModel, route) {
  const messages = [];

  if (body.system) {
    const sysText = extractTextFromAnthropicContent(body.system);
    if (sysText) {
      messages.push({ role: "system", content: sysText });
    }
  }

  for (const msg of body.messages || []) {
    const role = msg.role;
    const content = msg.content;
    if (typeof content === "string") {
      messages.push({ role, content });
      continue;
    }
    if (!Array.isArray(content)) continue;

    if (role === "assistant") {
      const textParts = [];
      const toolCalls = [];
      for (const b of content) {
        if (!b) continue;
        if (b.type === "text" && b.text) {
          textParts.push(b.text);
        } else if (b.type === "tool_use") {
          toolCalls.push({
            id: b.id || "call_" + Math.random().toString(36).slice(2, 10),
            type: "function",
            function: {
              name: b.name,
              arguments: typeof b.input === "string" ? b.input : JSON.stringify(b.input || {}),
            },
          });
        }
      }
      const m = { role: "assistant", content: textParts.length > 0 ? textParts.join("\n") : null };
      if (toolCalls.length > 0) m.tool_calls = toolCalls;
      messages.push(m);
    } else if (role === "user") {
      const userParts = [];
      const flushUserParts = () => {
        if (userParts.length === 0) return;
        const allText = userParts.every((p) => p.type === "text");
        messages.push({
          role: "user",
          content: allText ? userParts.map((p) => p.text).join("\n") : userParts.slice(),
        });
        userParts.length = 0;
      };

      for (const b of content) {
        if (!b) continue;
        if (b.type === "tool_result") {
          flushUserParts();
          const toolContent =
            typeof b.content === "string"
              ? b.content
              : Array.isArray(b.content)
              ? extractTextFromAnthropicContent(b.content) || JSON.stringify(b.content)
              : JSON.stringify(b.content || "");
          messages.push({
            role: "tool",
            tool_call_id: b.tool_use_id,
            content: toolContent,
          });
        } else if (b.type === "text") {
          userParts.push({ type: "text", text: b.text || "" });
        } else if (b.type === "image" && b.source && b.source.type === "base64") {
          userParts.push({
            type: "image_url",
            image_url: {
              url: `data:${b.source.media_type || "image/png"};base64,${b.source.data}`,
            },
          });
        }
      }
      flushUserParts();
    }
  }

  const maxTokens = Math.min(
    Number(body.max_tokens || route.maxOutputTokens || 16384),
    Number(route.maxOutputTokens || 64000)
  );

  const out = {
    model: upstreamModel,
    messages,
    stream: Boolean(body.stream),
    max_tokens: maxTokens,
  };

  if (body.stream) {
    out.stream_options = { include_usage: true };
  }
  if (typeof body.temperature === "number") out.temperature = body.temperature;
  if (typeof body.top_p === "number") out.top_p = body.top_p;
  if (Array.isArray(body.stop_sequences) && body.stop_sequences.length > 0) {
    out.stop = body.stop_sequences;
  }
  if (Array.isArray(body.tools) && body.tools.length > 0) {
    out.tools = body.tools
      .filter((t) => t && t.name)
      .map((t) => ({
        type: "function",
        function: {
          name: t.name,
          description: t.description || "",
          parameters: t.input_schema || { type: "object", properties: {} },
        },
      }));
  }
  if (body.tool_choice && typeof body.tool_choice === "object") {
    if (body.tool_choice.type === "auto") out.tool_choice = "auto";
    else if (body.tool_choice.type === "any") out.tool_choice = "required";
    else if (body.tool_choice.type === "tool" && body.tool_choice.name) {
      out.tool_choice = { type: "function", function: { name: body.tool_choice.name } };
    }
  }
  if (route.reasoningEffort) {
    out.reasoning_effort = route.reasoningEffort;
  }
  return out;
}

// --- SSE emitter with cc-switch's hold_block_stops_until_next_event ---
class AnthropicSseWriter {
  constructor(res) {
    this.res = res;
    this.heldStops = [];
  }

  emit(eventObj) {
    const frame = `event: ${eventObj.type}\ndata: ${JSON.stringify(eventObj)}\n\n`;
    if (eventObj.type === "content_block_stop") {
      this.heldStops.push(frame);
      return;
    }
    this.flushHeldStops();
    this.res.write(frame);
  }

  flushHeldStops() {
    while (this.heldStops.length > 0) {
      this.res.write(this.heldStops.shift());
    }
  }

  end() {
    this.flushHeldStops();
    this.res.end();
  }
}

async function handleOpenAIChatProxy(req, res, bodyObj, route, upstreamModel, requestedModel) {
  const oaBody = convertAnthropicToOpenAI(bodyObj, upstreamModel, route);
  const payload = Buffer.from(JSON.stringify(oaBody), "utf8");
  const targetUrl = route.isFullUrl
    ? route.baseUrl
    : route.baseUrl.replace(/\/+$/, "") + "/chat/completions";

  const headers = {
    "content-type": "application/json",
    "content-length": String(payload.length),
    authorization: `Bearer ${route.apiKey}`,
    "user-agent": "ExTerm-CC-Router/2.0",
  };

  const upstreamRes = await makeRequest(targetUrl, "POST", headers, payload);
  if (upstreamRes.statusCode < 200 || upstreamRes.statusCode >= 300) {
    const errBuf = await readBody(upstreamRes);
    res.writeHead(upstreamRes.statusCode || 502, { "content-type": "application/json" });
    res.end(
      JSON.stringify({
        type: "error",
        error: {
          type: "api_error",
          message: `Upstream ${route.name} HTTP ${upstreamRes.statusCode}: ${errBuf.toString("utf8").slice(0, 600)}`,
        },
      })
    );
    return;
  }

  const fallbackMsgId = "msg_" + Date.now().toString(36) + Math.random().toString(36).slice(2, 8);

  if (!bodyObj.stream) {
    const raw = await readBody(upstreamRes);
    const data = JSON.parse(raw.toString("utf8"));
    const choice = (data.choices && data.choices[0]) || {};
    const m = choice.message || {};
    const content = [];
    const reasoning = m.reasoning_content || m.reasoning;
    if (typeof reasoning === "string" && reasoning.length > 0) {
      content.push({ type: "thinking", thinking: reasoning });
    }
    for (const seg of extractChatContentSegments(m.content)) {
      if (seg.kind === "thinking") content.push({ type: "thinking", thinking: seg.value });
      else content.push({ type: "text", text: seg.value });
    }
    for (const tc of m.tool_calls || []) {
      let parsed = {};
      try {
        parsed = JSON.parse((tc.function && tc.function.arguments) || "{}");
      } catch {
        parsed = {};
      }
      content.push({
        type: "tool_use",
        id: tc.id || "toolu_" + Math.random().toString(36).slice(2, 10),
        name: tc.function && tc.function.name,
        input: parsed,
      });
    }
    if (content.length === 0) content.push({ type: "text", text: "" });
    res.writeHead(200, { "content-type": "application/json" });
    res.end(
      JSON.stringify({
        id: data.id || fallbackMsgId,
        type: "message",
        role: "assistant",
        model: requestedModel,
        content,
        stop_reason: mapStopReason(choice.finish_reason),
        stop_sequence: null,
        usage: buildAnthropicUsage(data.usage),
      })
    );
    return;
  }

  // Streaming SSE translation (ported from cc-switch streaming.rs)
  res.writeHead(200, {
    "content-type": "text/event-stream; charset=utf-8",
    "cache-control": "no-cache",
    connection: "keep-alive",
  });

  const sse = new AnthropicSseWriter(res);
  let messageId = "";
  let hasSentMessageStart = false;
  let nextContentIndex = 0;
  let currentNonToolType = null; // "thinking" | "text" | null
  let currentNonToolIndex = null;
  const inlineThink = new InlineThinkSplitter();
  const toolBlocks = new Map(); // oa tool index -> state
  const openToolIndices = new Set();
  let hasEmittedMessageDelta = false;
  let pendingMessageDelta = null; // { stopReason, usage }
  let latestUsage = null;
  let terminated = false;
  let lineBuf = "";

  const ensureMessageStart = (usageObj) => {
    if (hasSentMessageStart) return;
    hasSentMessageStart = true;
    sse.emit({
      type: "message_start",
      message: {
        id: messageId || fallbackMsgId,
        type: "message",
        role: "assistant",
        model: requestedModel,
        content: [],
        stop_reason: null,
        stop_sequence: null,
        usage: usageObj ? buildAnthropicUsage(usageObj) : { input_tokens: 0, output_tokens: 0 },
      },
    });
  };

  const emitNonToolDelta = (blockType, deltaText) => {
    if (!deltaText || deltaText.length === 0) return;
    if (currentNonToolType !== blockType) {
      if (currentNonToolIndex !== null) {
        sse.emit({ type: "content_block_stop", index: currentNonToolIndex });
      }
      const idx = nextContentIndex++;
      sse.emit({
        type: "content_block_start",
        index: idx,
        content_block:
          blockType === "thinking"
            ? { type: "thinking", thinking: "" }
            : { type: "text", text: "" },
      });
      currentNonToolType = blockType;
      currentNonToolIndex = idx;
    }
    sse.emit({
      type: "content_block_delta",
      index: currentNonToolIndex,
      delta:
        blockType === "thinking"
          ? { type: "thinking_delta", thinking: deltaText }
          : { type: "text_delta", text: deltaText },
    });
  };

  const flushInlineThink = () => {
    const fl = inlineThink.flush();
    if (fl.thinking) emitNonToolDelta("thinking", fl.thinking);
    if (fl.text) emitNonToolDelta("text", fl.text);
  };

  const closeOpenBlocks = () => {
    if (currentNonToolIndex !== null) {
      sse.emit({ type: "content_block_stop", index: currentNonToolIndex });
      currentNonToolIndex = null;
      currentNonToolType = null;
    }
    const sorted = Array.from(openToolIndices).sort((a, b) => a - b);
    for (const idx of sorted) {
      sse.emit({ type: "content_block_stop", index: idx });
    }
    openToolIndices.clear();
  };

  const finishStream = () => {
    if (terminated) return;
    terminated = true;
    ensureMessageStart(null);
    flushInlineThink();
    closeOpenBlocks();

    const stopReason = pendingMessageDelta ? pendingMessageDelta.stopReason : "end_turn";
    const usage =
      (pendingMessageDelta && pendingMessageDelta.usage) ||
      latestUsage || { input_tokens: 0, output_tokens: 0 };

    sse.emit({
      type: "message_delta",
      delta: { stop_reason: stopReason, stop_sequence: null },
      usage,
    });
    sse.emit({ type: "message_stop" });
    sse.end();
  };

  upstreamRes.on("data", (chunk) => {
    if (terminated) return;
    lineBuf += chunk.toString("utf8");
    let nl;
    while ((nl = lineBuf.indexOf("\n")) !== -1) {
      const line = lineBuf.slice(0, nl).trim();
      lineBuf = lineBuf.slice(nl + 1);
      if (!line || !line.startsWith("data:")) continue;
      const dataStr = line.slice(5).trim();
      if (dataStr === "[DONE]") {
        finishStream();
        return;
      }
      let evt;
      try {
        evt = JSON.parse(dataStr);
      } catch {
        continue;
      }
      if (!messageId && evt.id) messageId = evt.id;

      const chunkUsage = evt.usage ? buildAnthropicUsage(evt.usage) : null;
      if (chunkUsage) {
        latestUsage = chunkUsage;
        if (pendingMessageDelta) pendingMessageDelta.usage = chunkUsage;
      }

      const choice = evt.choices && evt.choices[0];
      if (!choice) continue;

      ensureMessageStart(evt.usage);

      const delta = choice.delta || {};
      const reasoning =
        typeof delta.reasoning === "string" && delta.reasoning.length > 0
          ? delta.reasoning
          : typeof delta.reasoning_content === "string" && delta.reasoning_content.length > 0
          ? delta.reasoning_content
          : "";

      if (reasoning.length > 0) {
        emitNonToolDelta("thinking", reasoning);
      }

      const segs = extractChatContentSegments(delta.content);
      for (const seg of segs) {
        if (seg.kind === "thinking") {
          emitNonToolDelta("thinking", seg.value);
        } else {
          const split = inlineThink.push(seg.value);
          if (split.thinking) emitNonToolDelta("thinking", split.thinking);
          if (split.text) emitNonToolDelta("text", split.text);
        }
      }

      if (Array.isArray(delta.tool_calls) && delta.tool_calls.length > 0) {
        flushInlineThink();
        if (currentNonToolIndex !== null) {
          sse.emit({ type: "content_block_stop", index: currentNonToolIndex });
          currentNonToolIndex = null;
          currentNonToolType = null;
        }
        for (const tc of delta.tool_calls) {
          const idxKey = typeof tc.index === "number" ? tc.index : 0;
          let st = toolBlocks.get(idxKey);
          if (!st) {
            st = {
              anthropicIndex: nextContentIndex++,
              id: "",
              name: "",
              started: false,
              pendingArgs: "",
              consecutiveWhitespace: 0,
              aborted: false,
            };
            toolBlocks.set(idxKey, st);
          }
          if (st.aborted) continue;
          if (tc.id) st.id = tc.id;
          if (tc.function && tc.function.name) st.name = tc.function.name;

          const shouldStart = !st.started && st.id.length > 0 && st.name.length > 0;
          if (shouldStart) {
            st.started = true;
            sse.emit({
              type: "content_block_start",
              index: st.anthropicIndex,
              content_block: { type: "tool_use", id: st.id, name: st.name, input: {} },
            });
            openToolIndices.add(st.anthropicIndex);
            if (st.pendingArgs.length > 0) {
              sse.emit({
                type: "content_block_delta",
                index: st.anthropicIndex,
                delta: { type: "input_json_delta", partial_json: st.pendingArgs },
              });
              st.pendingArgs = "";
            }
          }

          const argsDelta = tc.function && tc.function.arguments;
          if (typeof argsDelta === "string" && argsDelta.length > 0) {
            for (let i = 0; i < argsDelta.length; i++) {
              const ch = argsDelta[i];
              if (ch === " " || ch === "\n" || ch === "\r" || ch === "\t") {
                st.consecutiveWhitespace++;
              } else {
                st.consecutiveWhitespace = 0;
              }
            }
            if (st.consecutiveWhitespace >= INFINITE_WHITESPACE_THRESHOLD) {
              st.aborted = true;
              continue;
            }
            if (st.started) {
              sse.emit({
                type: "content_block_delta",
                index: st.anthropicIndex,
                delta: { type: "input_json_delta", partial_json: argsDelta },
              });
            } else {
              st.pendingArgs += argsDelta;
            }
          }
        }
      }

      if (typeof choice.finish_reason === "string" && choice.finish_reason.length > 0) {
        const stopReason = mapStopReason(choice.finish_reason);
        const usage = chunkUsage || latestUsage;
        if (hasEmittedMessageDelta) {
          if (pendingMessageDelta && usage) pendingMessageDelta.usage = usage;
          continue;
        }
        hasEmittedMessageDelta = true;
        flushInlineThink();
        closeOpenBlocks();
        pendingMessageDelta = { stopReason, usage };
      }
    }
  });

  upstreamRes.on("end", finishStream);
  upstreamRes.on("error", finishStream);
}

async function handleAnthropicPassthrough(req, res, rawPath, bodyObj, route, upstreamModel) {
  const forwardObj = Object.assign({}, bodyObj, { model: upstreamModel });
  const payload = Buffer.from(JSON.stringify(forwardObj), "utf8");
  const base = route.baseUrl.replace(/\/+$/, "");
  const cleanPath = rawPath.startsWith("/") ? rawPath : "/" + rawPath;
  const targetUrl = base + cleanPath;

  const headers = {};
  const skip = new Set(["host", "connection", "content-length", "transfer-encoding", "x-api-key", "authorization", "accept-encoding"]);
  for (const [k, v] of Object.entries(req.headers)) {
    if (!skip.has(k.toLowerCase()) && v !== undefined) {
      headers[k.toLowerCase()] = v;
    }
  }
  headers["content-type"] = "application/json";
  headers["content-length"] = String(payload.length);
  headers["x-api-key"] = route.apiKey;
  headers["authorization"] = `Bearer ${route.apiKey}`;
  if (!headers["anthropic-version"]) headers["anthropic-version"] = "2023-06-01";

  const upstreamRes = await makeRequest(targetUrl, req.method, headers, payload);
  const respHeaders = {};
  for (const k of ["content-type", "cache-control", "x-request-id", "request-id"]) {
    if (upstreamRes.headers[k]) respHeaders[k] = upstreamRes.headers[k];
  }
  res.writeHead(upstreamRes.statusCode || 502, respHeaders);
  upstreamRes.pipe(res);
}

async function handleAdminTest(req, res, rawBody) {
  const t0 = Date.now();
  try {
    const p = JSON.parse(rawBody.toString("utf8"));
    const isOa = p.apiFormat === "openai_chat";
    let testUrl = (p.baseUrl || "").trim().replace(/\/+$/, "");
    let method = "POST";
    let payload;
    const headers = { "content-type": "application/json" };

    if (isOa) {
      if (!p.isFullUrl && !testUrl.endsWith("/chat/completions")) {
        testUrl += "/chat/completions";
      }
      headers["authorization"] = `Bearer ${p.apiKey || ""}`;
      payload = Buffer.from(
        JSON.stringify({
          model: p.defaultModel || "hy4std",
          messages: [{ role: "user", content: "hi" }],
          max_tokens: 4,
          stream: false,
        })
      );
    } else {
      testUrl += "/v1/messages";
      headers["x-api-key"] = p.apiKey || "";
      headers["authorization"] = `Bearer ${p.apiKey || ""}`;
      headers["anthropic-version"] = "2023-06-01";
      payload = Buffer.from(
        JSON.stringify({
          model: p.defaultModel || "claude-opus-5.5",
          max_tokens: 4,
          messages: [{ role: "user", content: "hi" }],
        })
      );
    }
    headers["content-length"] = String(payload.length);
    const up = await makeRequest(testUrl, method, headers, payload, 15000);
    const body = await readBody(up);
    const ms = Date.now() - t0;
    const ok = up.statusCode >= 200 && up.statusCode < 300;
    res.writeHead(200, { "content-type": "application/json" });
    res.end(
      JSON.stringify({
        ok,
        status: up.statusCode,
        latencyMs: ms,
        detail: ok ? "OK" : body.toString("utf8").slice(0, 180),
      })
    );
  } catch (e) {
    res.writeHead(200, { "content-type": "application/json" });
    res.end(
      JSON.stringify({
        ok: false,
        status: 0,
        latencyMs: Date.now() - t0,
        detail: String(e && e.message ? e.message : e),
      })
    );
  }
}

const server = http.createServer(async (req, res) => {
  try {
    const reqUrl = new URL(req.url, `http://${HOST}:${PORT}`);
    if (reqUrl.pathname === "/health") {
      let routeCount = 0;
      let mode = "hybrid";
      try {
        const c = loadConfig();
        routeCount = getRoutes(c).length;
        mode = c.mode || "hybrid";
      } catch {}
      res.writeHead(200, { "content-type": "application/json" });
      res.end(JSON.stringify({ ok: true, pid: process.pid, uptimeMs: Date.now() - START_TIME, routeCount, mode }));
      return;
    }

    const rawBody = await readBody(req);
    if (reqUrl.pathname === "/admin/test" && req.method === "POST") {
      await handleAdminTest(req, res, rawBody);
      return;
    }

    const cfg = loadConfig();

    if (req.method === "GET" && reqUrl.pathname.endsWith("/models")) {
      const models = [];
      for (const r of getRoutes(cfg)) {
        if (r.enabled === false) continue;
        for (const m of r.models || []) {
          models.push({ id: (r.prefix || "") + m, object: "model", owned_by: r.name });
        }
      }
      res.writeHead(200, { "content-type": "application/json" });
      res.end(JSON.stringify({ object: "list", data: models }));
      return;
    }

    let bodyObj = {};
    if (rawBody.length > 0) {
      bodyObj = JSON.parse(rawBody.toString("utf8"));
    }

    const requestedModel = bodyObj.model || "";
    const { route, upstreamModel } = resolveRoute(cfg, requestedModel);
    if (!route) {
      res.writeHead(500, { "content-type": "application/json" });
      res.end(JSON.stringify({ error: { type: "router_error", message: "No matching route configured" } }));
      return;
    }

    if (reqUrl.pathname.includes("count_tokens") && route.apiFormat === "openai_chat") {
      const est = Math.max(1, Math.ceil(rawBody.length / 3.5));
      res.writeHead(200, { "content-type": "application/json" });
      res.end(JSON.stringify({ input_tokens: est }));
      return;
    }

    if (route.apiFormat === "openai_chat") {
      await handleOpenAIChatProxy(req, res, bodyObj, route, upstreamModel, requestedModel);
    } else {
      await handleAnthropicPassthrough(req, res, reqUrl.pathname + reqUrl.search, bodyObj, route, upstreamModel);
    }
  } catch (err) {
    if (!res.headersSent) {
      res.writeHead(502, { "content-type": "application/json" });
      res.end(
        JSON.stringify({
          type: "error",
          error: { type: "router_error", message: String(err && err.message ? err.message : err) },
        })
      );
    } else {
      res.end();
    }
  }
});

server.on("error", (err) => {
  if (err && err.code === "EADDRINUSE") {
    console.log(`[exterm-cc-router] port ${PORT} already active, exiting cleanly`);
    process.exit(0);
  }
  console.error("[exterm-cc-router] server error:", err);
  process.exit(1);
});

server.listen(PORT, HOST, () => {
  console.log(`[exterm-cc-router] v2 listening on http://${HOST}:${PORT} (config=${CONFIG_PATH})`);
});
