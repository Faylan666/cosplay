package com.cos.common;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.List;

public final class ChatApi {
    private ChatApi() {}

    public interface Progress {
        void update(String text);
    }

    public static String string(JSONObject object, String key) {
        Object value = object.opt(key);
        return value instanceof String ? (String) value : "";
    }

    public static String lastUserMessage(List<JSONObject> messages) {
        if (messages.isEmpty()) return "";
        JSONObject latest = messages.get(messages.size() - 1);
        String who = string(latest, "who");
        if (who.isEmpty()) who = string(latest, "role");
        return "user".equals(who) ? string(latest, "content") : "";
    }

    /** Uses a fixed prompt and returns only a diagnostic label, never the response body. */
    public static String testConnection(String base, String key, String model) {
        if (!isValidBase(base)) return "服务地址无效，请检查 Base URL";
        if (key.isEmpty()) return "请先填写 API Key";
        try {
            JSONObject message = new JSONObject().put("role", "user").put("content", "Reply with OK.");
            JSONObject body = new JSONObject().put("model", model).put("stream", false)
                    .put("max_tokens", 16).put("messages", new JSONArray().put(message));
            String reply = new Request(base, key).execute(body, null, 10_000, 15_000);
            return reply.isEmpty() ? "服务已响应，但没有返回可用回复" : "连接成功，模型已返回回复";
        } catch (HttpError e) {
            return e.getMessage();
        } catch (java.net.SocketTimeoutException e) {
            return "连接或读取超时";
        } catch (java.net.UnknownHostException e) {
            return "无法解析服务地址";
        } catch (Exception e) {
            return "连接失败或响应格式不兼容";
        }
    }

    private static final class HttpError extends IOException {
        HttpError(int status) {
            super(description(status) + "（HTTP " + status + "）");
        }

        private static String description(int status) {
            switch (status) {
                case 401:
                case 403: return "鉴权失败，请检查 API Key 和模型权限";
                case 404: return "接口或模型未找到，请检查地址和模型名称";
                case 429: return "服务限流或用量已达上限";
                default: return status >= 500 ? "模型服务暂时出错" : "服务拒绝了请求，请检查模型和服务配置";
            }
        }
    }

    public static boolean isValidBase(String base) {
        try {
            endpoint(base);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    static URL endpoint(String base) throws Exception {
        URI uri = new URI(base.trim());
        if (!("https".equalsIgnoreCase(uri.getScheme()) || "http".equalsIgnoreCase(uri.getScheme()))
                || uri.getHost() == null || uri.getRawUserInfo() != null || uri.getRawFragment() != null) {
            throw new IOException("Base URL 必须是有效的 HTTP 或 HTTPS 地址");
        }
        String path = uri.getRawPath().replaceAll("/+$", "");
        if (!path.endsWith("/chat/completions")) path += "/chat/completions";
        String query = uri.getRawQuery();
        return new URI(uri.getScheme() + "://" + uri.getRawAuthority() + path
                + (query == null ? "" : "?" + query)).toURL();
    }

    public static final class Request {
        private final String base;
        private final String key;
        private HttpURLConnection connection;
        private boolean cancelled;

        public Request(String base, String key) {
            this.base = base;
            this.key = key;
        }

        public void cancel() {
            HttpURLConnection old;
            synchronized (this) {
                cancelled = true;
                old = connection;
                connection = null;
            }
            if (old != null) new Thread(old::disconnect).start();
        }

        public synchronized boolean isCancelled() {
            return cancelled;
        }

        public String execute(JSONObject body, Progress progress) throws Exception {
            return execute(body, progress, 20_000, progress == null ? 120_000 : 180_000);
        }

        private String execute(JSONObject body, Progress progress, int connectTimeout, int readTimeout) throws Exception {
            boolean streaming = progress != null;
            HttpURLConnection conn = (HttpURLConnection) endpoint(base).openConnection();
            try {
                synchronized (this) {
                    if (cancelled) throw new IOException("请求已中断");
                    connection = conn;
                }
                conn.setInstanceFollowRedirects(false);
                conn.setRequestMethod("POST");
                conn.setConnectTimeout(connectTimeout);
                conn.setReadTimeout(readTimeout);
                conn.setDoOutput(true);
                conn.setRequestProperty("Content-Type", "application/json; charset=utf-8");
                if (!key.isEmpty()) conn.setRequestProperty("Authorization", "Bearer " + key);
                conn.setRequestProperty("Accept", streaming ? "text/event-stream, application/json"
                        : "application/json");

                byte[] payload = body.toString().getBytes(StandardCharsets.UTF_8);
                try (OutputStream out = conn.getOutputStream()) {
                    out.write(payload);
                }
                int status = conn.getResponseCode();
                // Providers may echo credentials or the prompt in their error bodies.
                if (status < 200 || status >= 300) throw new HttpError(status);
                try (BufferedReader in = new BufferedReader(new InputStreamReader(
                        conn.getInputStream(), StandardCharsets.UTF_8))) {
                    String line;
                    do {
                        line = in.readLine();
                        if (line == null) throw new IOException("API 返回了空响应");
                        if (line.startsWith("\uFEFF")) line = line.substring(1);
                    } while (line.trim().isEmpty());
                    if (streaming && !line.trim().startsWith("{")) return readEvents(in, line, progress);
                    StringBuilder json = new StringBuilder(line);
                    while ((line = in.readLine()) != null) json.append('\n').append(line);
                    return readMessage(json.toString());
                } catch (JSONException invalid) {
                    throw new IOException("API 返回格式无效");
                }
            } finally {
                synchronized (this) {
                    if (connection == conn) connection = null;
                }
                conn.disconnect();
            }
        }

    }

    private static void checkFinish(String reason) throws IOException {
        if ("length".equals(reason)) throw new IOException("回复达到长度上限，未保存不完整的内容，请缩短请求后重试");
        if ("content_filter".equals(reason)) throw new IOException("回复被 API 内容筛选拦截");
    }

    private static JSONObject choice(JSONObject response) throws IOException {
        if (response.has("error") && !response.isNull("error")) {
            throw new IOException("API 返回了错误，请检查模型与服务配置");
        }
        JSONArray choices = response.optJSONArray("choices");
        return choices == null ? null : choices.optJSONObject(0);
    }

    private static String readMessage(String json) throws JSONException, IOException {
        JSONObject result = choice(new JSONObject(json));
        if (result != null) checkFinish(string(result, "finish_reason"));
        JSONObject message = result == null ? null : result.optJSONObject("message");
        return message == null ? "" : string(message, "content").trim();
    }

    private static String readEvents(BufferedReader in, String line, Progress progress) throws Exception {
        StringBuilder event = new StringBuilder();
        StringBuilder answer = new StringBuilder();
        long lastUpdate = 0;
        do {
            if (line.startsWith("data:")) {
                if (event.length() > 0) event.append('\n');
                event.append(line.substring(5).trim());
                String data = event.toString();
                if ("[DONE]".equals(data)) return answer.toString().trim();
                if (!data.isEmpty()) {
                    JSONObject chunk;
                    try {
                        chunk = new JSONObject(data);
                    } catch (JSONException incompleteEvent) {
                        continue;
                    }
                    event.setLength(0);
                    JSONObject first = choice(chunk);
                    if (first == null) continue;
                    String reason = string(first, "finish_reason");
                    checkFinish(reason);
                    JSONObject delta = first.optJSONObject("delta");
                    if (delta == null) delta = first.optJSONObject("message");
                    if (delta != null) {
                        String piece = string(delta, "content");
                        if (!piece.isEmpty()) {
                            answer.append(piece);
                            long now = System.nanoTime();
                            if (lastUpdate == 0 || now - lastUpdate >= 50_000_000L) {
                                progress.update(answer.toString());
                                lastUpdate = now;
                            }
                        }
                    }
                    // 部分兼容服务用 finish_reason 结束回复，但仍保持 HTTP 连接。
                    if (!reason.isEmpty() && !"null".equals(reason)) return answer.toString().trim();
                }
            } else if (line.isEmpty() && event.length() > 0) {
                throw new IOException("API 返回了无效的流式数据");
            }
        } while ((line = in.readLine()) != null);
        throw new IOException("回复流提前结束，请重试");
    }
}
