package com.cos.common;

import java.io.IOException;
import java.net.HttpURLConnection;
import java.util.*;
import org.json.*;

/** Adapts the app's text-only chat transcript at the transport boundary. */
public enum ModelProtocol {
    OPENAI("OpenAI", "/chat/completions"),
    ANTHROPIC("Anthropic", "/messages"),
    RESPONSES("Responses", "/responses");

    public final String label;
    final String path;
    ModelProtocol(String label, String path) { this.label=label; this.path=path; }

    String path(String base, boolean models, String host) {
        String root=base.replaceAll("/+$","");
        for (String suffix:new String[]{"/chat/completions","/messages","/responses","/models"}) {
            if (root.endsWith(suffix)) {
                root=root.substring(0,root.length()-suffix.length());
                return root+(models?"/models":path);
            }
        }
        // Preserve unversioned OpenAI-compatible gateways used by older installations.
        if (root.isEmpty() && (this!=OPENAI || "api.openai.com".equalsIgnoreCase(host))) root="/v1";
        return root+(models?"/models":path);
    }

    void authenticate(HttpURLConnection conn, String key) throws IOException {
        if (!key.matches("[ -~]*")) throw new IOException("请检查 API Key 格式");
        if (this==ANTHROPIC) {
            conn.setRequestProperty("anthropic-version","2023-06-01");
            if (!key.isEmpty()) conn.setRequestProperty("x-api-key",key);
        } else if (!key.isEmpty()) conn.setRequestProperty("Authorization","Bearer "+key);
    }

    JSONObject body(JSONObject original) throws JSONException {
        if (this==OPENAI) return original;
        boolean claude=this==ANTHROPIC;
        JSONObject wire=new JSONObject().put("model",original.getString("model"))
                .put("stream",original.optBoolean("stream",false));
        StringBuilder system=new StringBuilder();
        JSONArray rows=original.getJSONArray("messages"), input=new JSONArray();
        for (int i=0;i<rows.length();i++) {
            JSONObject m=rows.getJSONObject(i);
            String role=m.getString("role"), text=m.getString("content");
            if (text.isEmpty()) continue;
            if ("system".equals(role)) {
                if (system.length()>0) system.append("\n\n");
                system.append(text);
            } else {
                if (claude && input.length()==0 && "assistant".equals(role))
                    input.put(new JSONObject().put("role","user").put("content","【对话开始】"));
                input.put(new JSONObject().put("role",role).put("content",text));
            }
        }
        if (system.length()>0) wire.put(claude?"system":"instructions",system.toString());
        wire.put(claude?"messages":"input",input);
        int max=original.optInt("max_tokens",4096);
        if (claude) {
            wire.put("max_tokens",max);
            if (original.has("temperature"))
                wire.put("temperature",Math.min(1.0,original.getDouble("temperature")));
        } else {
            wire.put("store",false).put("max_output_tokens",Math.max(16,max));
            String model=wire.getString("model").toLowerCase(Locale.ROOT);
            if (original.has("temperature") && !model.matches(".*(gpt-5|o[134](-.*|$)).*"))
                wire.put("temperature",original.get("temperature"));
        }
        return wire;
    }

    private static IOException invalid() { return new IOException("模型服务返回错误或格式不兼容，请检查模型与协议"); }

    private static void check(JSONObject obj) throws IOException {
        String status=ChatApi.string(obj,"status"), stop=ChatApi.string(obj,"stop_reason");
        if ("incomplete".equals(status) || "max_tokens".equals(stop) || "model_context_window_exceeded".equals(stop))
            throw new IOException("回复未完成或达到长度上限，请调整输出上限后重试");
        if (!obj.isNull("error") || "error".equals(obj.optString("type"))
                || (!status.isEmpty() && !"completed".equals(status))
                || (!stop.isEmpty() && !"end_turn".equals(stop) && !"stop_sequence".equals(stop))) throw invalid();
    }

    private static void blocks(StringBuilder out, JSONArray parts, String type) {
        for (int i=0;parts!=null && i<parts.length();i++) {
            JSONObject block=parts.optJSONObject(i);
            if (block!=null && type.equals(block.optString("type"))) out.append(ChatApi.string(block,"text"));
        }
    }

    String text(JSONObject response) throws IOException {
        check(response);
        StringBuilder out=new StringBuilder();
        if (this==ANTHROPIC) blocks(out,response.optJSONArray("content"),"text");
        else {
            JSONArray output=response.optJSONArray("output");
            for (int i=0;output!=null && i<output.length();i++) {
                JSONObject item=output.optJSONObject(i);
                if (item!=null && "message".equals(item.optString("type"))) {
                    check(item);
                    blocks(out,item.optJSONArray("content"),"output_text");
                }
            }
            if (out.length()==0) out.append(ChatApi.string(response,"output_text"));
        }
        if (out.toString().trim().isEmpty()) throw invalid();
        return out.toString().trim();
    }

    /** Only terminal events finish a stream. Never render reasoning, signatures or tool JSON. */
    boolean event(JSONObject obj, String event, StringBuilder out) throws IOException {
        String type=obj.optString("type",event);
        if ("error".equals(type) || !obj.isNull("error")) throw invalid();
        if (this==ANTHROPIC) {
            if ("message_stop".equals(type)) return true;
            JSONObject delta=obj.optJSONObject("delta");
            if ("message_delta".equals(type) && delta!=null) check(delta);
            if ("content_block_start".equals(type)) {
                JSONObject part=obj.optJSONObject("content_block");
                if (part!=null && "text".equals(part.optString("type"))) out.append(ChatApi.string(part,"text"));
            }
            if ("content_block_delta".equals(type) && delta!=null && "text_delta".equals(delta.optString("type")))
                out.append(ChatApi.string(delta,"text"));
        } else {
            if ("response.output_text.delta".equals(type)) out.append(ChatApi.string(obj,"delta"));
            if ("response.failed".equals(type) || "response.incomplete".equals(type)
                    || "response.cancelled".equals(type)) throw invalid();
            if ("response.completed".equals(type)) {
                JSONObject response=obj.optJSONObject("response");
                if (response!=null) {
                    check(response);
                    if (out.length()==0) out.append(text(response));
                }
                return true;
            }
        }
        return false;
    }
}
