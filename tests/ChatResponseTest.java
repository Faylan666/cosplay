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

    public static void main(String[] args) throws Exception {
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
