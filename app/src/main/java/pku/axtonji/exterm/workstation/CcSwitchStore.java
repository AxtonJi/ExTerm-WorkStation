package pku.axtonji.exterm.workstation;

import android.content.Context;
import android.util.Base64;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

public class CcSwitchStore {

    private static final String TAG = "ExTermCcSwitch";
    public static final String ROUTER_URL = "http://127.0.0.1:15723";

    public static class ProviderRoute {
        public String id;
        public String name;
        public String prefix;
        public String apiFormat = "anthropic"; // "anthropic" | "openai_chat"
        public boolean isFullUrl = false;
        public String baseUrl = "";
        public String apiKey = "";
        public String defaultModel = "";
        public List<String> models = new ArrayList<>();
        public boolean enabled = true;
        public String reasoningEffort = "";
        public int maxOutputTokens = 64000;

        public String fullModelId(String model) {
            return (prefix != null ? prefix : "") + model;
        }

        public JSONObject toJson() {
            JSONObject o = new JSONObject();
            try {
                o.put("id", id);
                o.put("name", name);
                o.put("prefix", prefix);
                o.put("apiFormat", apiFormat);
                o.put("isFullUrl", isFullUrl);
                o.put("baseUrl", baseUrl);
                o.put("apiKey", apiKey);
                o.put("defaultModel", defaultModel);
                JSONArray arr = new JSONArray();
                for (String m : models) arr.put(m);
                o.put("models", arr);
                o.put("enabled", enabled);
                if (reasoningEffort != null && !reasoningEffort.isEmpty()) {
                    o.put("reasoningEffort", reasoningEffort);
                }
                if (maxOutputTokens > 0) {
                    o.put("maxOutputTokens", maxOutputTokens);
                }
            } catch (Exception ignored) {
            }
            return o;
        }

        public static ProviderRoute fromJson(JSONObject o, int fallbackIdx) {
            ProviderRoute r = new ProviderRoute();
            r.name = o.optString("name", "Provider " + (fallbackIdx + 1));
            r.id = o.optString("id", slugify(r.name) + "_" + fallbackIdx);
            r.prefix = o.optString("prefix", "ccs-claude-" + slugify(r.id) + "--");
            r.apiFormat = o.optString("apiFormat", "anthropic");
            r.isFullUrl = o.optBoolean("isFullUrl", false);
            r.baseUrl = o.optString("baseUrl", "");
            r.apiKey = o.optString("apiKey", "");
            r.defaultModel = o.optString("defaultModel", "");
            r.enabled = o.optBoolean("enabled", true);
            r.reasoningEffort = o.optString("reasoningEffort", "");
            r.maxOutputTokens = o.optInt("maxOutputTokens", 64000);
            JSONArray arr = o.optJSONArray("models");
            if (arr != null) {
                for (int i = 0; i < arr.length(); i++) {
                    String m = arr.optString(i, "").trim();
                    if (!m.isEmpty()) r.models.add(m);
                }
            }
            if (r.models.isEmpty() && !r.defaultModel.isEmpty()) {
                r.models.add(r.defaultModel);
            }
            if (r.defaultModel.isEmpty() && !r.models.isEmpty()) {
                r.defaultModel = r.models.get(0);
            }
            return r;
        }
    }

    public static class RouterConfig {
        public String mode = "hybrid"; // "hybrid" | "direct"
        public String activeProviderId = "";
        public String opusModel = "";
        public String sonnetModel = "";
        public String haikuModel = "";
        public String subagentModel = "";
        public List<ProviderRoute> routes = new ArrayList<>();

        public JSONObject toJson() {
            JSONObject root = new JSONObject();
            try {
                root.put("mode", mode);
                root.put("activeProviderId", activeProviderId);
                JSONObject slots = new JSONObject();
                slots.put("opusModel", opusModel);
                slots.put("sonnetModel", sonnetModel);
                slots.put("haikuModel", haikuModel);
                slots.put("subagentModel", subagentModel);
                root.put("slots", slots);
                JSONArray arr = new JSONArray();
                for (ProviderRoute r : routes) arr.put(r.toJson());
                root.put("routes", arr);
            } catch (Exception ignored) {
            }
            return root;
        }

        public static RouterConfig fromJson(JSONObject o) {
            RouterConfig c = new RouterConfig();
            if (o == null) return c;
            c.mode = o.optString("mode", "hybrid");
            c.activeProviderId = o.optString("activeProviderId", "");
            JSONObject slots = o.optJSONObject("slots");
            if (slots != null) {
                c.opusModel = slots.optString("opusModel", "");
                c.sonnetModel = slots.optString("sonnetModel", "");
                c.haikuModel = slots.optString("haikuModel", "");
                c.subagentModel = slots.optString("subagentModel", "");
            }
            JSONArray arr = o.optJSONArray("routes");
            if (arr != null) {
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject ro = arr.optJSONObject(i);
                    if (ro != null) c.routes.add(ProviderRoute.fromJson(ro, i));
                }
            }
            if (c.activeProviderId.isEmpty() && !c.routes.isEmpty()) {
                c.activeProviderId = c.routes.get(0).id;
            }
            return c;
        }
    }

    public static class HealthStatus {
        public boolean running;
        public int pid;
        public int routeCount;
        public String mode = "hybrid";
    }

    public static class TestResult {
        public boolean ok;
        public int status;
        public int latencyMs;
        public String detail = "";
    }

    public static String slugify(String s) {
        if (s == null) return "custom";
        String clean = s.toLowerCase().replaceAll("[^a-z0-9]+", "-").replaceAll("^-|-$", "");
        return clean.isEmpty() ? ("p" + Math.abs(s.hashCode() % 10000)) : clean;
    }

    private static String resolveRootfsPathShell() {
        return "ROOTFS='" + EnvironmentProvisioner.ROOTFS_TERMUX_PATH + "'; "
                + "[ -x \"$ROOTFS/bin/bash\" ] || ROOTFS='" + EnvironmentProvisioner.ROOTFS_FALLBACK_PATH + "'";
    }

    public static RouterConfig loadConfig() {
        String su = ShellProfile.resolveSuBinary();
        if ("/system/bin/sh".equals(su)) return new RouterConfig();

        String cmd = resolveRootfsPathShell()
                + "; if [ -s \"$ROOTFS/root/.claude/exterm-router.json\" ]; then cat \"$ROOTFS/root/.claude/exterm-router.json\"; fi";
        String raw = runSuCapture(su, cmd, 8);
        RouterConfig cfg = new RouterConfig();
        if (raw != null && raw.trim().startsWith("{")) {
            try {
                cfg = RouterConfig.fromJson(new JSONObject(raw));
            } catch (Exception e) {
                Log.w(TAG, "Failed to parse exterm-router.json", e);
            }
        }

        // Fill slots from /root/.claude/settings.json if missing
        if (cfg.opusModel.isEmpty() || cfg.haikuModel.isEmpty()) {
            String setRaw = runSuCapture(su, resolveRootfsPathShell()
                    + "; if [ -s \"$ROOTFS/root/.claude/settings.json\" ]; then cat \"$ROOTFS/root/.claude/settings.json\"; fi", 8);
            if (setRaw != null && setRaw.trim().startsWith("{")) {
                try {
                    JSONObject setObj = new JSONObject(setRaw);
                    JSONObject env = setObj.optJSONObject("env");
                    if (env != null) {
                        if (cfg.opusModel.isEmpty()) cfg.opusModel = env.optString("ANTHROPIC_DEFAULT_OPUS_MODEL", "");
                        if (cfg.sonnetModel.isEmpty()) cfg.sonnetModel = env.optString("ANTHROPIC_DEFAULT_SONNET_MODEL", "");
                        if (cfg.haikuModel.isEmpty()) cfg.haikuModel = env.optString("ANTHROPIC_DEFAULT_HAIKU_MODEL", "");
                        if (cfg.subagentModel.isEmpty()) cfg.subagentModel = env.optString("CLAUDE_CODE_SUBAGENT_MODEL", cfg.haikuModel);
                    }
                } catch (Exception ignored) {
                }
            }
        }
        return cfg;
    }

    public static boolean saveAndApply(Context context, RouterConfig cfg) {
        String su = ShellProfile.resolveSuBinary();
        if ("/system/bin/sh".equals(su)) return false;

        try {
            // Load existing settings.json to preserve permissions, modelSettings, etc.
            String existingRaw = runSuCapture(su, resolveRootfsPathShell()
                    + "; if [ -s \"$ROOTFS/root/.claude/settings.json\" ]; then cat \"$ROOTFS/root/.claude/settings.json\"; fi", 8);
            JSONObject settings = (existingRaw != null && existingRaw.trim().startsWith("{"))
                    ? new JSONObject(existingRaw)
                    : new JSONObject();

            JSONObject env = settings.optJSONObject("env");
            if (env == null) env = new JSONObject();

            ProviderRoute activeRoute = null;
            for (ProviderRoute r : cfg.routes) {
                if (r.id != null && r.id.equals(cfg.activeProviderId)) {
                    activeRoute = r;
                    break;
                }
            }
            if (activeRoute == null && !cfg.routes.isEmpty()) {
                activeRoute = cfg.routes.get(0);
                cfg.activeProviderId = activeRoute.id;
            }

            if ("direct".equals(cfg.mode) && activeRoute != null && !"openai_chat".equals(activeRoute.apiFormat)) {
                env.put("ANTHROPIC_BASE_URL", activeRoute.baseUrl);
                env.put("ANTHROPIC_AUTH_TOKEN", activeRoute.apiKey);
                String defModel = activeRoute.defaultModel;
                if (!defModel.isEmpty()) {
                    env.put("ANTHROPIC_MODEL", defModel);
                    env.put("ANTHROPIC_DEFAULT_OPUS_MODEL", defModel);
                    env.put("ANTHROPIC_DEFAULT_OPUS_MODEL_NAME", defModel);
                    env.put("ANTHROPIC_DEFAULT_SONNET_MODEL", defModel);
                    env.put("ANTHROPIC_DEFAULT_SONNET_MODEL_NAME", defModel);
                    env.put("ANTHROPIC_DEFAULT_HAIKU_MODEL", defModel);
                    env.put("ANTHROPIC_DEFAULT_HAIKU_MODEL_NAME", defModel);
                    env.put("CLAUDE_CODE_SUBAGENT_MODEL", defModel);
                }
                JSONArray opts = new JSONArray();
                for (String m : activeRoute.models) {
                    JSONObject o = new JSONObject();
                    o.put("model", m);
                    o.put("label", m + "（" + activeRoute.name + "）");
                    o.put("description", activeRoute.name + " / " + m);
                    opts.put(o);
                }
                JSONObject picker = new JSONObject();
                picker.put("replaceBuiltInOptions", true);
                picker.put("options", opts);
                settings.put("modelPicker", picker);
            } else {
                // Hybrid router mode (or OpenAI Chat direct through local translator)
                env.put("ANTHROPIC_BASE_URL", ROUTER_URL);
                env.put("ANTHROPIC_AUTH_TOKEN", "exterm-local-hybrid");

                String fallbackFull = activeRoute != null
                        ? activeRoute.fullModelId(activeRoute.defaultModel)
                        : "ccs-claude-kiro--claude-opus-5.5";

                String opus = !cfg.opusModel.isEmpty() ? cfg.opusModel : fallbackFull;
                String sonnet = !cfg.sonnetModel.isEmpty() ? cfg.sonnetModel : opus;
                String haiku = !cfg.haikuModel.isEmpty() ? cfg.haikuModel : sonnet;
                String sub = !cfg.subagentModel.isEmpty() ? cfg.subagentModel : haiku;

                if ("direct".equals(cfg.mode) && activeRoute != null) {
                    opus = activeRoute.fullModelId(activeRoute.defaultModel);
                    sonnet = opus;
                    haiku = opus;
                    sub = opus;
                }

                env.remove("ANTHROPIC_MODEL");
                env.put("ANTHROPIC_DEFAULT_OPUS_MODEL", opus);
                env.put("ANTHROPIC_DEFAULT_OPUS_MODEL_NAME", shortModelLabel(opus));
                env.put("ANTHROPIC_DEFAULT_SONNET_MODEL", sonnet);
                env.put("ANTHROPIC_DEFAULT_SONNET_MODEL_NAME", shortModelLabel(sonnet));
                env.put("ANTHROPIC_DEFAULT_FABLE_MODEL", opus);
                env.put("ANTHROPIC_DEFAULT_FABLE_MODEL_NAME", shortModelLabel(opus));
                env.put("ANTHROPIC_DEFAULT_HAIKU_MODEL", haiku);
                env.put("ANTHROPIC_DEFAULT_HAIKU_MODEL_NAME", shortModelLabel(haiku));
                env.put("CLAUDE_CODE_SUBAGENT_MODEL", sub);

                JSONArray opts = new JSONArray();
                for (ProviderRoute r : cfg.routes) {
                    if (!r.enabled) continue;
                    for (String m : r.models) {
                        JSONObject o = new JSONObject();
                        o.put("model", r.fullModelId(m));
                        o.put("label", m + "（" + r.name + "）");
                        o.put("description", r.name + " / " + m);
                        opts.put(o);
                    }
                }
                JSONObject picker = new JSONObject();
                picker.put("replaceBuiltInOptions", true);
                picker.put("options", opts);
                settings.put("modelPicker", picker);
            }

            env.put("CLAUDE_CODE_DISABLE_NONESSENTIAL_TRAFFIC", "1");
            env.put("CLAUDE_CODE_AUTO_MODE_SERVER", "0");
            settings.put("env", env);
            settings.put("skipDangerousModePermissionPrompt", true);

            String routerB64 = Base64.encodeToString(
                    cfg.toJson().toString(2).getBytes(StandardCharsets.UTF_8), Base64.NO_WRAP);
            String settingsB64 = Base64.encodeToString(
                    settings.toString(2).getBytes(StandardCharsets.UTF_8), Base64.NO_WRAP);

            String writeCmd = resolveRootfsPathShell()
                    + "; mkdir -p \"$ROOTFS/root/.claude\""
                    + "; echo '" + routerB64 + "' | base64 -d > \"$ROOTFS/root/.claude/exterm-router.json\""
                    + "; echo '" + settingsB64 + "' | base64 -d > \"$ROOTFS/root/.claude/settings.json\""
                    + "; chmod 600 \"$ROOTFS/root/.claude/exterm-router.json\" \"$ROOTFS/root/.claude/settings.json\""
                    + "; if [ -d /data/data/com.termux/files/home ]; then"
                    + "    mkdir -p /data/data/com.termux/files/home/.claude;"
                    + "    echo '" + settingsB64 + "' | base64 -d > /data/data/com.termux/files/home/.claude/settings.json;"
                    + "    TUID=$(stat -c %u /data/data/com.termux 2>/dev/null || echo 10303);"
                    + "    chown $TUID:$TUID /data/data/com.termux/files/home/.claude/settings.json;"
                    + "    chmod 600 /data/data/com.termux/files/home/.claude/settings.json;"
                    + "  fi"
                    + "; echo SAVED_OK";

            String res = runSuCapture(su, writeCmd, 10);
            boolean ok = res != null && res.contains("SAVED_OK");
            if (ok && !checkRouterHealth().running) {
                deployAndRestartRouter(context);
            }
            return ok;
        } catch (Exception e) {
            Log.e(TAG, "saveAndApply failed", e);
            return false;
        }
    }

    public static boolean deployAndRestartRouter(Context context) {
        String su = ShellProfile.resolveSuBinary();
        if ("/system/bin/sh".equals(su)) return false;

        try {
            byte[] jsBytes = readAssetBytes(context, "exterm-cc-router.js");
            String jsB64 = Base64.encodeToString(jsBytes, Base64.NO_WRAP);

            HealthStatus before = checkRouterHealth();
            String killCmd = (before.running && before.pid > 1)
                    ? "kill " + before.pid + " 2>/dev/null || true; sleep 1"
                    : "true";
            String deployScript = resolveRootfsPathShell()
                    + "; mkdir -p \"$ROOTFS/usr/local/bin\" \"$ROOTFS/root/.claude\""
                    + "; echo '" + jsB64 + "' | base64 -d > \"$ROOTFS/usr/local/bin/exterm-cc-router\""
                    + "; chmod 755 \"$ROOTFS/usr/local/bin/exterm-cc-router\""
                    + "; " + killCmd
                    + "; echo DEPLOYED_ROUTER";
            runSuCapture(su, deployScript, 10);

            String startInner = resolveRootfsPathShell()
                    + "; mkdir -p \"$ROOTFS/proc\" \"$ROOTFS/sys\" \"$ROOTFS/dev\" \"$ROOTFS/tmp\""
                    + "; mount -t proc proc \"$ROOTFS/proc\" 2>/dev/null || true"
                    + "; mount --bind /dev \"$ROOTFS/dev\" 2>/dev/null || true"
                    + "; mount -t tmpfs tmpfs \"$ROOTFS/tmp\" 2>/dev/null || true"
                    + "; chroot \"$ROOTFS\" /usr/bin/env -i HOME=/root USER=root PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin /bin/sh -c 'nohup /usr/bin/setsid node /usr/local/bin/exterm-cc-router >/root/.claude/exterm-router.log 2>&1 </dev/null &'"
                    + "; sleep 1";
            runSuCapture(su, ShellProfile.wrapInPrivateMountNamespace(startInner), 12);
            return checkRouterHealth().running;
        } catch (Exception e) {
            Log.e(TAG, "deployAndRestartRouter failed", e);
            return false;
        }
    }

    public static HealthStatus checkRouterHealth() {
        HealthStatus hs = new HealthStatus();
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(ROUTER_URL + "/health").openConnection();
            conn.setConnectTimeout(1500);
            conn.setReadTimeout(1500);
            if (conn.getResponseCode() == 200) {
                String body = readStream(conn.getInputStream());
                JSONObject o = new JSONObject(body);
                hs.running = o.optBoolean("ok", true);
                hs.pid = o.optInt("pid", 0);
                hs.routeCount = o.optInt("routeCount", 0);
                hs.mode = o.optString("mode", "hybrid");
            }
        } catch (Exception ignored) {
            hs.running = false;
        } finally {
            if (conn != null) conn.disconnect();
        }
        return hs;
    }

    public static TestResult testProvider(ProviderRoute route) {
        TestResult tr = new TestResult();
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(ROUTER_URL + "/admin/test").openConnection();
            conn.setRequestMethod("POST");
            conn.setConnectTimeout(5000);
            conn.setReadTimeout(18000);
            conn.setDoOutput(true);
            conn.setRequestProperty("Content-Type", "application/json");
            byte[] payload = route.toJson().toString().getBytes(StandardCharsets.UTF_8);
            try (OutputStream os = conn.getOutputStream()) {
                os.write(payload);
            }
            String body = readStream(conn.getResponseCode() < 400 ? conn.getInputStream() : conn.getErrorStream());
            JSONObject o = new JSONObject(body);
            tr.ok = o.optBoolean("ok", false);
            tr.status = o.optInt("status", 0);
            tr.latencyMs = o.optInt("latencyMs", 0);
            tr.detail = o.optString("detail", "");
        } catch (Exception e) {
            tr.ok = false;
            tr.detail = "请先启动本地路由 (" + e.getMessage() + ")";
        } finally {
            if (conn != null) conn.disconnect();
        }
        return tr;
    }

    public static String shortModelLabel(String fullId) {
        if (fullId == null) return "";
        int idx = fullId.indexOf("--");
        return idx >= 0 ? fullId.substring(idx + 2) : fullId;
    }

    private static byte[] readAssetBytes(Context ctx, String name) throws Exception {
        try (InputStream is = ctx.getAssets().open(name);
             ByteArrayOutputStream bos = new ByteArrayOutputStream()) {
            byte[] buf = new byte[8192];
            int n;
            while ((n = is.read(buf)) > 0) bos.write(buf, 0, n);
            return bos.toByteArray();
        }
    }

    private static String readStream(InputStream is) throws Exception {
        if (is == null) return "";
        StringBuilder sb = new StringBuilder();
        try (BufferedReader br = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8))) {
            String line;
            while ((line = br.readLine()) != null) sb.append(line).append('\n');
        }
        return sb.toString();
    }

    private static String runSuCapture(String su, String script, int timeoutSec) {
        Process p = null;
        try {
            p = new ProcessBuilder(su, "-mm", "-c", script).redirectErrorStream(true).start();
            boolean done = p.waitFor(timeoutSec, TimeUnit.SECONDS);
            if (!done) {
                p.destroyForcibly();
                return null;
            }
            return readStream(p.getInputStream());
        } catch (Exception e) {
            return null;
        } finally {
            if (p != null) {
                try {
                    p.destroy();
                } catch (Exception ignored) {
                }
            }
        }
    }
}
