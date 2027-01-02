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
import java.util.*;
import java.util.regex.Pattern;

public final class ChatApi {
    private ChatApi() {}

    // Bound each JSON response or SSE event, and the accumulated reply, but
    // not the total size of the SSE envelope (which may include reasoning).
    private static final int MAX_RESPONSE=8*1024*1024;
    private static void limit(int length) throws IOException {
        if (length>MAX_RESPONSE) throw new IOException("API 响应过大，请缩短回复后重试");
    }

    public static final String ADDRESS_HINT = "请使用 HTTPS。Android 7.0 起仅允许 localhost、127.0.0.1 和模拟器宿主地址 10.0.2.2 使用 HTTP。";

    public static final String ADDRESS_ERROR = "服务地址无效。"+ADDRESS_HINT;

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
        return testConnection(new Request(base,key),model);
    }

    public static String testConnection(Request request, String model) {
        String base=request.base, key=request.key;
        if (!isValidBase(base)) return ADDRESS_ERROR;
        if (key.isEmpty()) return "请先填写 API Key";
        try {
            JSONObject message = new JSONObject().put("role", "user").put("content", "Reply with OK.");
            JSONObject body = new JSONObject().put("model", model).put("stream", false)
                    .put("max_tokens", 16).put("messages", new JSONArray().put(message));
            String reply = request.execute(body, null, 10_000, 15_000);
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

    static final class HttpError extends IOException {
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
        return canUseBase(base, Integer.MAX_VALUE);
    }

    // Android 6 has only the global manifest switch. Host exceptions start at API 24.
    public static boolean canUseBase(String base, int sdk) {
        try {
            URL url = endpoint(base);
            return sdk >= 24 || "https".equalsIgnoreCase(url.getProtocol());
        } catch (Exception invalid) {
            return false;
        }
    }

    static URL endpoint(String base) throws Exception {
        return endpoint(base, ModelProtocol.OPENAI, false);
    }

    static URL endpoint(String base, ModelProtocol protocol, boolean models) throws Exception {
        URI uri;
        try {
            uri = new URI(base == null ? "" : base.trim()).parseServerAuthority();
        } catch (java.net.URISyntaxException invalid) {
            // Parser exceptions may include credentials, paths or query parameters.
            throw new IOException(ADDRESS_ERROR);
        }
        String host = uri.getHost();
        boolean secure = "https".equalsIgnoreCase(uri.getScheme());
        boolean local = "http".equalsIgnoreCase(uri.getScheme()) &&
                ("localhost".equalsIgnoreCase(host) || "127.0.0.1".equals(host) || "10.0.2.2".equals(host));
        if ((!secure && !local) || host == null || uri.getRawUserInfo() != null
                || uri.getRawFragment() != null || uri.getPort() == 0 || uri.getPort() > 65535) {
            throw new IOException(ADDRESS_ERROR);
        }
        // Never resolve localhost via DNS or forward a local credential to a system proxy.
        String authority = uri.getRawAuthority();
        if (local) {
            authority = "localhost".equalsIgnoreCase(host) ? "127.0.0.1" : host;
            if (uri.getPort() > 0) authority += ":" + uri.getPort();
        }
        String path = protocol.path(uri.getRawPath(),models,host);
        String query = uri.getRawQuery();
        return new URI(uri.getScheme() + "://" + authority + path
                + (query == null ? "" : "?" + query)).toURL();
    }

    public static final class Request {
        private static final Pattern INVALID_ID=Pattern.compile("[\\p{Cc}\\p{Cf}\\p{Zl}\\p{Zp}]");
        private final StringBuilder streamed = new StringBuilder();
        public String partial() { return streamed.toString(); }

        private final String base;
        private final String key;
        private final ModelProtocol protocol;
        private final String headers;
        private HttpURLConnection connection;
        private boolean cancelled;

        public Request(String base, String key) {
            this(base,key,ModelProtocol.OPENAI,"");
        }

        public Request(String base, String key, ModelProtocol protocol, String headers) {
            this.base=base;
            this.key=key;
            this.protocol=protocol;
            this.headers=headers;
        }

        JSONObject wire(JSONObject body) throws JSONException { return protocol.body(body); }

        String identity(String endpoint) {
            if (headers.isEmpty() && protocol==ModelProtocol.OPENAI) return endpoint;
            return endpoint+"\n"+protocol.name()+"\n"+headers;
        }

        private HttpURLConnection open(boolean models,String cursor) throws Exception {
            URL url=endpoint(base,protocol,models);
            if (!cursor.isEmpty()) {
                String separator=url.getQuery()==null?"?":"&";
                url=new URL(url.toExternalForm()+separator+"after_id="+java.net.URLEncoder.encode(cursor,"UTF-8"));
            }
            HttpURLConnection conn=(HttpURLConnection) ("http".equalsIgnoreCase(url.getProtocol())
                    ? url.openConnection(java.net.Proxy.NO_PROXY) : url.openConnection());
            conn.setInstanceFollowRedirects(false);
            protocol.authenticate(conn,key);
            for (Map.Entry<String,String> entry:extraHeaders(headers).entrySet())
                conn.setRequestProperty(entry.getKey(),entry.getValue());
            synchronized (this) {
                if (cancelled) throw new IOException("请求已中断");
                connection=conn;
            }
            return conn;
        }

        private void close(HttpURLConnection conn) {
            synchronized (this) { if (connection==conn) connection=null; }
            conn.disconnect();
        }

        public List<String> models() throws Exception {
            SortedSet<String> ids=new TreeSet<>();
            Set<String> cursors=new HashSet<>();
            String cursor="";
            for (int page=0;page<10;page++) {
                checkCancelled();
                HttpURLConnection conn=open(true,cursor);
                try {
                    conn.setRequestMethod("GET");
                    conn.setRequestProperty("Accept","application/json");
                    conn.setConnectTimeout(10000);
                    conn.setReadTimeout(15000);
                    int status=conn.getResponseCode();
                    if (status<200 || status>=300) throw new HttpError(status);
                    StringBuilder json=new StringBuilder();
                    try (InputStreamReader in=new InputStreamReader(conn.getInputStream(),StandardCharsets.UTF_8)) {
                        char[] buf=new char[4096];
                        for (int n;(n=in.read(buf))!=-1;) {
                            checkCancelled();
                            if (json.length()+n>4194304) throw new IOException("模型列表过大，请手动输入模型");
                            json.append(buf,0,n);
                        }
                    }
                    JSONObject list=parseObject(json);
                    JSONArray data=list.optJSONArray("data");
                    if (data==null) throw new IOException("模型列表格式不兼容，请手动输入模型");
                    for (int i=0;i<data.length();i++) {
                        if ((i&255)==0) checkCancelled();
                        JSONObject row=data.optJSONObject(i);
                        String id=row==null?"":string(row,"id").trim();
                        if (!id.isEmpty() && id.length()<=256 && !id.equals(key)
                                && !INVALID_ID.matcher(id).find()) ids.add(id);
                    }
                    String next=string(list,"last_id");
                    if (protocol!=ModelProtocol.ANTHROPIC || !list.optBoolean("has_more")
                            || next.isEmpty() || next.length()>256 || !cursors.add(next)) break;
                    cursor=next;
                } catch (JSONException invalid) {
                    throw new IOException("模型列表格式不兼容，请手动输入模型");
                } finally { close(conn); }
            }
            checkCancelled();
            return new ArrayList<>(ids);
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

        private void checkCancelled() throws IOException {
            if (isCancelled() || Thread.currentThread().isInterrupted()) throw new IOException("请求已中断");
        }

        private BufferedReader response(HttpURLConnection conn) throws IOException {
            // BufferedReader.readLine() on an unbounded line would otherwise
            // allocate the entire response before the size check.
            return new BufferedReader(new java.io.FilterReader(new InputStreamReader(
                    conn.getInputStream(),StandardCharsets.UTF_8)) {
                int pending;
                @Override public int read(char[] chars,int start,int length) throws IOException {
                    checkCancelled();
                    int n=super.read(chars,start,length);
                    for (int i=start;i<start+n;i++) {
                        char c=chars[i];
                        if (c=='\n' || c=='\r') pending=0;
                        else if (++pending>MAX_RESPONSE) limit(pending);
                    }
                    return n;
                }
            });
        }

        public String execute(JSONObject body, Progress progress) throws Exception {
            return execute(body, progress, 20_000, progress == null ? 120_000 : 180_000);
        }

        private String execute(JSONObject body, Progress progress, int connectTimeout, int readTimeout) throws Exception {
            streamed.setLength(0);
            boolean streaming = progress != null;
            HttpURLConnection conn=open(false,"");
            try {
                conn.setRequestMethod("POST");
                conn.setConnectTimeout(connectTimeout);
                conn.setReadTimeout(readTimeout);
                conn.setDoOutput(true);
                conn.setRequestProperty("Content-Type", "application/json; charset=utf-8");
                conn.setRequestProperty("Accept", streaming ? "text/event-stream, application/json"
                        : "application/json");

                byte[] payload = wire(body).toString().getBytes(StandardCharsets.UTF_8);
                conn.setFixedLengthStreamingMode(payload.length);
                try (OutputStream out = conn.getOutputStream()) {
                    out.write(payload);
                }
                int status = conn.getResponseCode();
                // Providers may echo credentials or the prompt in their error bodies.
                if (status < 200 || status >= 300) throw new HttpError(status);
                try (BufferedReader in = response(conn)) {
                    String line;
                    do {
                        line = in.readLine();
                        if (line == null) throw new IOException("API 返回了空响应");
                        if (line.startsWith("\uFEFF")) line = line.substring(1);
                    } while (line.trim().isEmpty());
                    if (streaming && !line.trim().startsWith("{")) return readEvents(in,line,progress,streamed,protocol,this);
                    StringBuilder json = new StringBuilder(line);
                    while ((line=in.readLine())!=null) {
                        limit(json.length()+1+line.length());
                        json.append('\n').append(line);
                    }
                    checkCancelled();
                    JSONObject message=parseObject(json);
                    checkCancelled();
                    return protocol==ModelProtocol.OPENAI ? readMessage(message) : protocol.text(message);
                } catch (JSONException invalid) {
                    throw new IOException("API 返回格式无效");
                }
            } finally {
                close(conn);
            }
        }

    }

    public static Map<String,String> extraHeaders(String raw) throws IOException {
        Map<String,String> fields=new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        for (String line:raw.split("\n")) {
            if (line.trim().isEmpty()) continue;
            int split=line.indexOf(':');
            String name=split<0?"":line.substring(0,split).trim();
            String value=line.substring(split+1).trim();
            if (!name.matches("(?i)x-[a-z0-9_-]{1,60}|openai-project|openai-organization|anthropic-beta")
                    || name.equalsIgnoreCase("x-api-key") || fields.containsKey(name) || fields.size()>=10
                    || !value.matches("[ -~]{1,1024}") || line.indexOf('\r')>=0)
                throw new IOException("请检查附加请求头的名称和值，不能重复或覆盖鉴权");
            fields.put(name,value);
        }
        return fields;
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

    private static String readMessage(JSONObject json) throws IOException {
        JSONObject result = choice(json);
        if (result != null) checkFinish(string(result, "finish_reason"));
        JSONObject message = result == null ? null : result.optJSONObject("message");
        return message == null ? "" : string(message, "content").trim();
    }

    // org.json descends recursively. Check the nesting before parsing any
    // large provider object, including non-streamed replies and model pages.
    private static final int MAX_DEPTH=512;
    private static JSONObject parseObject(StringBuilder text) throws JSONException {
        if (text.length()>MAX_DEPTH) new JsonStructure().scan(text);
        return new JSONObject(text.toString());
    }

    private static final class JsonStructure {
        int depth;
        char quote;
        boolean escaped;
        void scan(CharSequence fragment) throws JSONException {
            for (int i=0;i<fragment.length();i++) {
                char c=fragment.charAt(i);
                if (quote!=0) {
                    if (escaped) escaped=false;
                    else if (c=='\\') escaped=true;
                    else if (c==quote) quote=0;
                } else if (c=='"' || c=='\'') quote=c;
                else if (c=='{' || c=='[') depth++;
                else if (c=='}' || c==']') depth--;
                if (depth<0 || depth>MAX_DEPTH) throw new JSONException("invalid JSON nesting");
            }
        }
    }

    // A proxy may split one JSON object into many data lines, or omit
    // blank lines between complete objects. Parse each completed object once.
    private static final class EventData {
        final StringBuilder buffer=new StringBuilder();
        final JsonStructure shape=new JsonStructure();
        boolean append(String fragment) throws IOException {
            limit(buffer.length()+fragment.length()+(buffer.length()>0?1:0));
            if (buffer.length()>0) { buffer.append('\n'); shape.escaped=false; }
            buffer.append(fragment);
            try { shape.scan(fragment); }
            catch (JSONException invalid) { throw new IOException("API 返回了无效的流式数据"); }
            return buffer.length()>0 && shape.quote==0 && shape.depth==0;
        }
    }

    private static String readEvents(BufferedReader in,String line,Progress progress,StringBuilder answer,
                                     ModelProtocol protocol,Request request) throws Exception {
        String type="";
        EventData event=new EventData();
        long lastUpdate = 0;
        do {
            request.checkCancelled();
            if (line.startsWith("event:")) type=line.substring(6).trim();
            if (line.startsWith("data:")) {
                String fragment=line.substring(5).trim();
                if (protocol==ModelProtocol.OPENAI && event.buffer.length()==0 && "[DONE]".equals(fragment))
                    return answer.toString().trim();
                if (event.append(fragment)) {
                    JSONObject chunk;
                    try { chunk=new JSONObject(event.buffer.toString()); }
                    catch (JSONException invalid) { throw new IOException("API 返回了无效的流式数据"); }
                    event.buffer.setLength(0);
                    if (protocol!=ModelProtocol.OPENAI) {
                        int before=answer.length();
                        boolean finished=protocol.event(chunk,type,answer);
                        limit(answer.length());
                        type="";
                        if (finished) {
                            String complete=answer.toString().trim();
                            if (complete.isEmpty()) throw new IOException("模型未返回正文");
                            return complete;
                        }
                        long now=System.nanoTime();
                        if (answer.length()>before && (lastUpdate==0 || now-lastUpdate>=50_000_000L)) {
                            progress.update(answer.toString());
                            lastUpdate=now;
                        }
                        continue;
                    }
                    JSONObject first = choice(chunk);
                    if (first == null) continue;
                    String reason = string(first, "finish_reason");
                    if ("content_filter".equals(reason)) {
                        answer.setLength(0);
                        checkFinish(reason);
                    }
                    JSONObject delta = first.optJSONObject("delta");
                    if (delta == null) delta = first.optJSONObject("message");
                    if (delta != null) {
                        String piece = string(delta, "content");
                        if (!piece.isEmpty()) {
                            limit(answer.length()+piece.length());
                            answer.append(piece);
                            long now = System.nanoTime();
                            if (lastUpdate == 0 || now - lastUpdate >= 50_000_000L) {
                                progress.update(answer.toString());
                                lastUpdate = now;
                            }
                        }
                    }
                    request.checkCancelled();
                    checkFinish(reason);
                    // 部分兼容服务用 finish_reason 结束回复，但仍保持 HTTP 连接。
                    if (!reason.isEmpty() && !"null".equals(reason)) return answer.toString().trim();
                }
            } else if (line.isEmpty() && event.buffer.length() > 0) {
                throw new IOException("API 返回了无效的流式数据");
            }
        } while ((line = in.readLine()) != null);
        throw new IOException("回复流提前结束，请重试");
    }
}
