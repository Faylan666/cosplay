import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.io.*;
import java.net.*;
import com.sun.net.httpserver.*;
import org.json.*;
import android.os.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.*;
import static org.junit.Assert.*;
import com.cos.common.*;

@RunWith(RobolectricTestRunner.class) @Config(sdk={23,34},manifest=Config.NONE)
public class DiaryWriterTest {
 HttpServer http;
 ChatApi.Request req;
 List<DiaryWriter.Job> jobs;
 AtomicInteger requests = new AtomicInteger();
 List<Integer> saved = new ArrayList<>();
 List<Integer> failure = new ArrayList<>();
 volatile boolean truncate;
 volatile String bodySeen = "";
 int finished = 0;
 @Before public void start() throws Exception {
   http = HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
   http.createContext("/api/chat/completions", exchange -> {
     int n = requests.incrementAndGet();
     bodySeen = new String(exchange.getRequestBody().readAllBytes(), "UTF-8");
     String result = n == 2 ? "{}" : "{\"choices\":[{\"message\":{\"content\":\"step-"+n+"\"}}]}";
     if (truncate) result = "{\"choices\":[{\"finish_reason\":\"length\",\"message\":{\"content\":\"半篇日记\"}}]}";
     byte[] raw = result.getBytes("UTF-8");
     exchange.sendResponseHeaders(n==2?500:200,raw.length);
     try(OutputStream out = exchange.getResponseBody()) { out.write(raw); }
   });
   http.start();
   req = new ChatApi.Request("http://127.0.0.1:"+http.getAddress().getPort()+"/api", "");
   List<JSONObject> log = new ArrayList<>();
   for(int i=0;i<3;i++) log.add(new JSONObject().put("who","user").put("content", "msg"+(i+1)));
   jobs = new ArrayList<>();
   for(DiaryBatch batch : DiaryBatch.plan(log,0,3,1,"梅",null,3))
      jobs.add(new DiaryWriter.Job("梅", batch,0, DiaryPrompt.build("fake","梅","林",batch.transcript)));
 }
 @After public void stop() { req.cancel(); http.stop(0); }
 void run(boolean manual, boolean cancel) throws Exception {
    new DiaryWriter(new Handler(Looper.getMainLooper()),req,jobs,manual,(job,reply,error,last)->{
      int i = job.batch.end;
      assertEquals(i, requests.get());
      assertTrue(bodySeen.contains("msg"+i));
      if(error==null) {
        assertEquals("step-"+i,reply.content);
        assertSame(job.batch.sources,reply.sources);
        saved.add(i);
      } else failure.add(i);
      if(last) finished++;
      return true;
    }).start();
    if(cancel) req.cancel();
    for(int tries=0; tries<(cancel?50:500) && finished==0; tries++) {
      Thread.sleep(10);
      Shadows.shadowOf(Looper.getMainLooper()).idle();
    }
 }
 @Test public void manual() throws Exception {
   run(true,false);
   assertEquals(2, requests.get());
   assertEquals(Arrays.asList(1),saved);
   assertEquals(Arrays.asList(2),failure);
   assertEquals(1,finished);
 }
 @Test public void multipleAuthorsAuto() throws Exception {
   run(false,false);
   assertEquals(3, requests.get());
   assertEquals(Arrays.asList(1,3),saved);
   assertEquals(Arrays.asList(2),failure);
   assertEquals(1,finished);
 }
 @Test public void truncatedResponseDoesNotAdvanceDiary() throws Exception {
   truncate = true;
   run(true, false);
   assertEquals(1, requests.get());
   assertTrue(saved.isEmpty());
   assertEquals(Arrays.asList(1), failure);
   assertEquals(1, finished);
 }
 @Test public void cancellation() throws Exception {
   run(true,true);
   assertTrue(requests.get()<2);
   assertTrue(saved.isEmpty());
   assertTrue(failure.isEmpty());
   assertEquals(0,finished);
 }
}
