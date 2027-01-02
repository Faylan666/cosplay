package com.cos.common;

import com.sun.net.httpserver.*;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.json.*;

public final class ModelProtocolTest {
    static void check(boolean ok,String label) { if (!ok) throw new AssertionError(label); }
    static volatile String path,method,auth,api,ver,header,body,reply;
    static volatile int status=200,cycleRequests;
    static String root;
    static void handle(HttpExchange e) throws IOException {
        path=e.getRequestURI().toString();
        method=e.getRequestMethod();
        Headers h=e.getRequestHeaders();
        auth=h.getFirst("Authorization");api=h.getFirst("x-api-key");
        ver=h.getFirst("anthropic-version");header=h.getFirst("X-Client");
        ByteArrayOutputStream bytes=new ByteArrayOutputStream();
        byte[] buf=new byte[4096];
        for (int len;(len=e.getRequestBody().read(buf))!=-1;) bytes.write(buf,0,len);
        body=bytes.toString("UTF-8");
        String value=path.contains("after_id=")?"{\"data\":[{\"id\":\"next\"}]}":reply;
        if (path.startsWith("/cycle/")) {
            cycleRequests++;
            String cursor=path.contains("after_id=one") ? "two" : "one";
            value="{\"has_more\":true,\"last_id\":\""+cursor+"\",\"data\":[{\"id\":\""+cursor+"\"}]}";
        }
        if (status==302) e.getResponseHeaders().set("Location",root+"/wrong");
        byte[] data=value.getBytes(StandardCharsets.UTF_8);
        e.sendResponseHeaders(status,data.length);
        try (OutputStream out=e.getResponseBody()) { out.write(data); }
    }
    interface Action { void run() throws Exception; }
    static void failure(Action action,String what) throws Exception {
        try { action.run();throw new AssertionError(what); }
        catch (IOException expected) { check(!expected.toString().contains("private-data"),"error leak"); }
    }
    static JSONObject row(String role,String text) throws Exception {
        return new JSONObject().put("role",role).put("content",text);
    }
    static String event(String type,String json) {return "event: "+type+"\ndata: "+json+"\n\n";}
    public static void main(String[] args) throws Exception {
        HttpServer server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        server.createContext("/",ModelProtocolTest::handle);
        server.start();
        try {
            root="http://127.0.0.1:"+server.getAddress().getPort();
            JSONObject input=new JSONObject().put("model","sample").put("max_tokens",120).put("temperature",1.5)
                    .put("stream",false).put("messages",new JSONArray().put(row("system","原卡"))
                    .put(row("assistant","开场白")).put(row("user","好久不见")));
            String original=input.toString();
            for (ModelProtocol mode:ModelProtocol.values()) {
                ChatApi.Request req=new ChatApi.Request(root+"/proxy/v1"+mode.path+"?v=1","private-data",mode,"X-Client: cos");
                reply="{\"data\":[{\"id\":\"z\"},{\"id\":\"a\"},{\"id\":\"a\"},null,{},"
                        +"{\"id\":\"private-data\"},{\"id\":\"bad\\nvalue\"}]}";
                check(req.models().equals(Arrays.asList("a","z")),"sorted distinct model list");
                check(path.equals("/proxy/v1/models?v=1") && method.equals("GET") && body.isEmpty(),"safe list");
                check("cos".equals(header),"custom header");
                if (mode==ModelProtocol.ANTHROPIC) {
                    check(auth==null && "private-data".equals(api) && "2023-06-01".equals(ver),"Anthropic credentials");
                    reply="{\"has_more\":true,\"last_id\":\"a&b\",\"data\":[{\"id\":\"a\"}]}";
                    check(req.models().equals(Arrays.asList("a","next")) && path.endsWith("&after_id=a%26b"),"cursor");
                    reply="{\"content\":[{\"type\":\"thinking\",\"thinking\":\"private-data\"},{\"type\":\"text\",\"text\":\"你好\"}],\"stop_reason\":\"end_turn\"}";
                } else {
                    check(api==null && "Bearer private-data".equals(auth),"bearer");
                    reply=mode==ModelProtocol.OPENAI?"{\"choices\":[{\"message\":{\"content\":\"你好\"}}]}":
                        "{\"status\":\"completed\",\"output\":[{\"type\":\"reasoning\"},{\"type\":\"message\",\"content\":[{\"type\":\"output_text\",\"text\":\"你好\"}]}]}";
                }
                check(req.execute(input,null).equals("你好"),"text "+mode);
                check(method.equals("POST") && path.equals("/proxy/v1"+mode.path+"?v=1"),"request path");
                JSONObject sent=new JSONObject(body);
                check(!body.contains("private-data") && original.equals(input.toString()),"immutable preview");
                if (mode==ModelProtocol.ANTHROPIC) {
                    check(sent.getString("system").equals("原卡") && sent.getDouble("temperature")==1
                            && sent.getJSONArray("messages").getJSONObject(0).getString("role").equals("user"),"messages");
                    check(mode.body(new JSONObject(input.toString()).put("max_tokens",null)).getInt("max_tokens")>0,"diary tokens");
                } else if (mode==ModelProtocol.RESPONSES) {
                    check(sent.getString("instructions").equals("原卡") && sent.getJSONArray("input").length()==2
                            && !sent.getBoolean("store") && !sent.has("messages") && sent.getInt("max_output_tokens")==120,"responses");
                }
                check(ChatApi.testConnection(req,"sample").contains("连接成功"),"test connection");
                status=401;reply="private-data";
                failure(req::models,"authentication");
                status=302;failure(req::models,"redirect");status=200;
                reply="not-json";failure(req::models,"malformed");
                reply="{\"data\":"+"[".repeat(1500)+"0"+"]".repeat(1500)+"}";
                failure(req::models,"nested directory");
                reply="{\"data\":[{\"id\":\"a\\u2028b\"},{\"id\":\"a\\u200bb\"},{\"id\":\"可用-1\"}]}";
                check(req.models().equals(Collections.singletonList("可用-1")),"Unicode ID boundaries");
                if (mode==ModelProtocol.OPENAI) continue;
                boolean claude=mode==ModelProtocol.ANTHROPIC;
                String part=claude?event("content_block_delta","{\"delta\":{\"type\":\"text_delta\",\"text\":\"答复\"}}")
                        :event("response.output_text.delta","{\"delta\":\"答复\"}");
                String done=claude?event("message_stop","{}"):event("response.completed","{\"response\":{\"status\":\"completed\"}}");
                String hidden=claude?event("content_block_delta","{\"delta\":{\"type\":\"thinking_delta\",\"thinking\":\"private-data\"}}")
                        :event("response.reasoning_text.delta","{\"delta\":\"private-data\"}");
                reply=hidden+part+done;
                JSONObject stream=new JSONObject(input.toString()).put("stream",true);
                check(req.execute(stream,s->check(!s.contains("private-data"),"hidden reasoning")).equals("答复"),"stream "+mode);
                reply=part;failure(()->req.execute(stream,s->{}),"truncated");
                check(req.partial().equals("答复"),"partial retained");
                reply=part+(claude?event("message_delta","{\"delta\":{\"stop_reason\":\"max_tokens\"}}"):event("response.incomplete","{}"))+done;
                failure(()->req.execute(stream,s->{}),"partial not complete");
                reply=event("error","{\"error\":{\"message\":\"private-data\"}}");
                failure(()->req.execute(stream,s->{}),"error");
                req.cancel();failure(req::models,"cancel");
            }
            ChatApi.Request cycle=new ChatApi.Request(root+"/cycle/v1","fixture",ModelProtocol.ANTHROPIC,"");
            check(cycle.models().equals(Arrays.asList("one","two")) && cycleRequests==3,"pagination loop");
            check(ChatApi.endpoint("https://api.anthropic.com",ModelProtocol.ANTHROPIC,false).getPath().equals("/v1/messages"),"root");
            check(ChatApi.endpoint("https://api.openai.com/v1/chat/completions",ModelProtocol.RESPONSES,false).getPath().equals("/v1/responses"),"switch");
            for (String s:new String[]{"X-Api-Key: other","Authorization: Bearer other","Host: bad","X-A: a\nX-a: b","X-a: x\rX: b"})
                failure(()->ChatApi.extraHeaders(s),"forbidden header");
            System.out.println("PASS three protocols, GET models, pagination, authentication, errors, cancellation, streaming and diagnostics");
        } finally { server.stop(0); }
    }
}
