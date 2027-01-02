package com.cos.common;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import org.json.JSONObject;

public class ChatResponseTest {
    private static String execute(String reply, int status, boolean stream) throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/chat/completions", call -> {
            call.getRequestBody().close();
            byte[] data = reply.getBytes(StandardCharsets.UTF_8);
            call.sendResponseHeaders(status, data.length);
            try (OutputStream out = call.getResponseBody()) { out.write(data); }
        });
        server.start();
        try {
            String base = "http://127.0.0.1:" + server.getAddress().getPort();
            return new ChatApi.Request(base, "sample-key").execute(new JSONObject(), stream ? text -> {} : null);
        } finally { server.stop(0); }
    }

    private static void reject(String response, int status, boolean stream, String expected) throws Exception {
        try {
            execute(response, status, stream);
            throw new AssertionError("Incomplete response accepted");
        } catch (IOException e) {
            String error = e.getMessage();
            if (!error.contains(expected) || error.contains("sample") || error.contains("private")) {
                throw new AssertionError("Unexpected public error");
            }
        }
    }

    private static void interrupted() throws Exception {
        HttpServer server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        String event="data: {\"choices\":[{\"delta\":{\"content\":\"%s\"}}]}\n\n";
        String[] replies={String.format(event,"雨停了。")+String.format(event,"天亮了。"),
                String.format(event,"天亮了。出发吧。")+"data: [DONE]\n\n",
                String.format(event,"另一个回答。")+"data: [DONE]\n\n"};
        java.util.concurrent.atomic.AtomicInteger index=new java.util.concurrent.atomic.AtomicInteger();
        server.createContext("/chat/completions",call->{
            call.getRequestBody().close();
            byte[] bytes=replies[index.getAndIncrement()].getBytes(StandardCharsets.UTF_8);
            call.sendResponseHeaders(200,bytes.length);
            try(OutputStream out=call.getResponseBody()){ out.write(bytes); }
        });
        server.start();
        try {
            ChatApi.Request request=new ChatApi.Request("http://127.0.0.1:"+server.getAddress().getPort(),"");
            try {
                request.execute(new JSONObject(),s->{});
                throw new AssertionError("missing DONE");
            } catch(IOException expected) {}
            String partial=request.partial();
            if(!partial.equals("雨停了。天亮了。")) throw new AssertionError(partial);
            String next=request.execute(new JSONObject(),s->{});
            if(!ChatFlow.merge(partial,next).equals("雨停了。天亮了。出发吧。")) throw new AssertionError(next);
            String fresh=request.execute(new JSONObject(),s->{});
            if(!fresh.equals("另一个回答。") || !request.partial().equals(fresh)) throw new AssertionError(fresh);
        } finally { server.stop(0); }
    }


    private static void splitEvents() throws Exception {
        String text="雨停了 🌦 · {括号} [方括号] 和 \"嵌套引号\" 以及 \\";
        StringBuilder event=new StringBuilder("\uFEFF: ping\r\ndata: {\r\ndata: \"choices\":[\r\n");
        event.append("data: {\"delta\":{\"content\":").append(JSONObject.quote(text)).append("}}\r\n");
        event.append("data: ], \"padding\":[\n");
        for (int i=0;i<2400;i++) event.append("data: {\"empty\":true},\n");
        event.append("data: {}]}\n");
        // The proxy suppresses the blank separator before the next chunk.
        event.append("data: {\"choices\":[{\"delta\":{\"content\":\"继续\"}}]}\ndata: [DONE]\n\n");
        if (!(text+"继续").equals(execute(event.toString(),200,true))) throw new AssertionError("SSE boundaries");
        reject("data: {\"choices\":[\n\n",200,true,"无效");
        reject("data: {\"choices\":\"secret\"}\ndata: {]",200,true,"API");
        reject("data: "+"[".repeat(513)+"\n",200,true,"无效");
        String nested="{\"choices\":"+"[".repeat(1600)+"0"+"]".repeat(1600)+"}";
        reject(nested,200,false,"格式无效");
        reject(nested,200,true,"格式无效");
        String brackets="[{\\\"".repeat(2000);
        String quoted="{\"choices\":[{\"message\":{\"content\":"+JSONObject.quote(brackets)+"}}]}";
        if (!brackets.equals(execute(quoted,200,false))) throw new AssertionError("literal brackets");
        reject("x".repeat(8*1024*1024+1),200,false,"过大");
    }

    private static void cancelDuringDispatch() throws Exception {
        HttpServer server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        String line="data: {\"choices\":[{\"delta\":{\"content\":\"开场\"},\"finish_reason\":\"stop\"}]}\n";
        server.createContext("/chat/completions",call->{
            call.getRequestBody().close();
            byte[] data=line.getBytes(StandardCharsets.UTF_8);
            call.sendResponseHeaders(200,data.length);
            try (OutputStream out=call.getResponseBody()) { out.write(data); }
        });
        server.start();
        try {
            ChatApi.Request request=new ChatApi.Request("http://127.0.0.1:"+server.getAddress().getPort(),"");
            try {
                request.execute(new JSONObject(),s->request.cancel());
                throw new AssertionError("cancelled in final progress callback");
            } catch (IOException expected) {
                if (!request.isCancelled()) throw expected;
            }
        } finally { server.stop(0); }
    }

    public static void main(String[] args) throws Exception {
        interrupted();
        splitEvents();
        cancelDuringDispatch();
        String partial = "{\"choices\":[{\"finish_reason\":\"length\",\"message\":{\"content\":\"半篇日记\"}}]}";
        reject(partial, 200, false, "长度");
        reject("data: " + partial.replace("message", "delta") + "\n\ndata: [DONE]\n\n", 200, true, "长度");
        reject("data: " + partial.replace("length", "content_filter") + "\n\n", 200, true, "筛选");
        reject("private context, sample-key", 401, false, "401");
        reject(new JSONObject().put("error", new JSONObject().put("code", "sample-key")).toString(), 200, false, "API");
        if (!"半篇日记".equals(execute(partial.replace("length", "stop"), 200, false)))
            throw new AssertionError("Complete response rejected");
        System.out.println("PASS truncated streams, diaries, HTTP/API error privacy and successful replies");
    }
}
