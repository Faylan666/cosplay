package com.cos.common;

import android.os.Handler;
import org.json.JSONObject;
import java.util.List;

/** Freeze request bodies on the UI thread. Persist each result before starting the next call. */
public final class DiaryWriter {
    public static final class Job {
        public final String name;
        public final DiaryBatch batch;
        public final int rounds;
        private final JSONObject body;

        public Job(String name, DiaryBatch batch, int rounds, JSONObject body) {
            this.name = name;
            this.batch = batch;
            this.rounds = rounds;
            this.body = body;
        }
    }

    public interface Save { boolean accept(Job job, DiaryReply reply, Exception error, boolean last); }

    public static void confirm(ChatControls.Dialogs dialogs, List<Job> jobs, Runnable one, Runnable many) {
        if (jobs.size() == 1) { one.run(); return; }
        int count = 0;
        for (Job job : jobs) count += job.batch.transcript.length();
        dialogs.create().setTitle("按聊天顺序补记")
                .setMessage("从最早未记的消息开始。连续补记将处理 " + count + " 条消息，调用模型 "
                        + jobs.size() + " 次，按服务商规则计费。每次最多补记 " + DiaryBatch.MAX_CALLS
                        + " 篇。中途失败或停止会保留已写好的日记。")
                .setNegativeButton("取消", null).setNeutralButton("只写一篇", (d, i) -> one.run())
                .setPositiveButton("补记 " + jobs.size() + " 篇", (d, i) -> many.run()).show();
    }

    private final Handler ui;
    private final ChatApi.Request request;
    private final List<Job> jobs;
    private final boolean manual;
    private final Save save;

    public DiaryWriter(Handler ui, ChatApi.Request request, List<Job> jobs, boolean manual, Save save) {
        this.ui = ui;
        this.request = request;
        this.jobs = jobs;
        this.manual = manual;
        this.save = save;
    }

    public void start() { send(0); }

    private void send(int index) {
        Job job = jobs.get(index);
        new Thread(() -> {
            try {
                DiaryReply reply = DiaryReply.parse(request.execute(job.body, null));
                reply.sources = job.batch.sources;
                reply.storyDay = job.batch.storyDay;
                ui.post(() -> finish(index, reply, null));
            } catch (Exception e) {
                ui.post(() -> finish(index, null, e));
            }
        }).start();
    }

    private void finish(int index, DiaryReply reply, Exception error) {
        if (request.isCancelled()) return;
        // Automatic jobs belong to different authors. An error for one must not cancel another's job.
        boolean last = index + 1 == jobs.size() || (manual && error != null);
        if (save.accept(jobs.get(index), reply, error, last) && !last) send(index + 1);
    }
}
