package com.cos.common;

import org.json.*;
import java.util.*;
import static com.cos.common.StoryBook.put;

/**
 * Archive-local, ordered history of story changes. A report is a separate piece
 * of evidence, never an ACL grant on its source. The root ID is for local
 * navigation only; a recipient need not even know the original subject.
 */
final class PlotJournal {
    static final int LIMIT = 1024, MAX_LENGTH = 1024 * 1024;
    static final String CLUE="线索", ARC="剧情线", PROMISE="约定", ITEM="物品", SCENE="场景变化", PLAN="计划";
    static final String[] GOALS={"近期目标","长期愿望","日程"};
    static final String[] PRIORITIES={"高","中","低"};
    static final String[] KINDS = {CLUE, ARC, PROMISE, ITEM, SCENE, PLAN};
    static final String RECORD="亲历", RELAY="转述", DOUBT="存疑", CLARIFY="澄清";
    static final String ROOM="room", PERSON="person", SOLO="solo", SELF="self";
    static final String[] SCENE_FIELDS = {"环境与天气", "当前事件", "所在地点"};

    static String[] states(String kind) {
        switch (kind) {
            case CLUE: return new String[]{"已知", "待核实", "已查明", "已推翻"};
            case ARC: return new String[]{"进行中", "暂搁", "已完结", "已放弃"};
            case PROMISE: return new String[]{"待兑现", "已兑现", "已失约", "已取消"};
            case ITEM: return new String[]{"持有", "存放", "遗失", "已消耗"};
            case PLAN: return new String[]{"计划中","进行中","受阻","已完成","已取消"};
            case SCENE: return SCENE_FIELDS;
            default: throw new IllegalArgumentException("未知的剧情类型");
        }
    }

    static final class Draft {
        String kind=CLUE, mode=RECORD, scope=SOLO;
        String subject="", text="", state="", holder="", place="", by="", via="";
        String actor="", horizon=GOALS[0], priority="中", blocker="";
        String day="", time="", gate="", outcome="";
        PlotTime due=PlotTime.NONE, until=PlotTime.NONE;
        final Set<String> to=new LinkedHashSet<>();
        int line=-1; // original, zero-based message number, not an index in the visible slice
        String proof="";

        Draft addressed(String scope, Collection<String> ids) {
            this.scope=scope;
            to.clear();
            if (ids!=null) to.addAll(ids);
            return this;
        }

        Draft source(List<JSONObject> rows, int index) {
            line=index;
            proof=index<0 ? "" : fingerprint(rows.get(index));
            return this;
        }

        JSONObject freeze(String track,int at) {
            String id=UUID.randomUUID().toString();
            JSONObject e=put(new JSONObject(),"id",id);
            put(e,"track",track.isEmpty()?id:track);
            put(e,"at",at);
            put(e,"kind",kind);
            put(e,"mode",mode);
            put(e,"scope",scope);
            put(e,"to",new JSONArray(to));
            put(e,"text",text.trim());
            if (!day.isEmpty()) put(e,"day",day);
            if (!time.isEmpty()) put(e,"time",time);
            if (line>=0) {
                put(e,"line",line);
                put(e,"proof",proof);
            }
            if (RECORD.equals(mode)) {
                put(e,"subject",subject.trim());
                if (PLAN.equals(kind)) {
                    put(e,"actor",actor);
                    put(e,"horizon",horizon);
                    put(e,"priority",priority);
                    put(e,"blocker",blocker.trim());
                }
                put(e,"state",state.isEmpty()?states(kind)[0]:state);
                if (!holder.isEmpty()) put(e,"holder",holder);
                if (!place.trim().isEmpty()) put(e,"place",place.trim());
                if (!gate.isEmpty()) {
                    put(e,"gate",gate);
                    put(e,"outcome",outcome);
                }
                if (until!=PlotTime.NONE) {
                    put(e,"endDay",until.day);
                    put(e,"endTime",until.time);
                }
                if (!due.day.isEmpty()) {
                    put(e,"due",due.day);
                    put(e,"hour",due.time);
                }
            } else if (!by.isEmpty()) {
                put(e,"by",by);
                put(e,"via",via);
            }
            return e;
        }
    }

    static final class Entry {
        private final JSONObject data;
        final String id, track, kind, mode, scope, text, subject, state, holder, place, by, via, day, time, gate, outcome;
        final String actor, horizon, priority, blocker;
        final Set<String> to;
        final int at, line;
        final PlotTime due, until;

        Entry(JSONObject object, boolean group) throws JSONException {
            data=object;
            id=required("id",80);
            track=required("track",80);
            kind=required("kind",12);
            mode=required("mode",8);
            scope=required("scope",12);
            text=required("text",320);
            at=object.getInt("at");
            line=object.optInt("line",-1);
            day=field("day",64);
            time=field("time",64);
            require(at>=0 && line>=-1 && (line<at || object.optBoolean("outsideTurn")),
                    "来源消息位置无效");
            if (line>=0) required("proof",64);
            Set<String> ids=new LinkedHashSet<>();
            JSONArray people=object.getJSONArray("to");
            for(int i=0;i<people.length();i++) {
                String uid=people.getString(i);
                require(people.get(i) instanceof String && !uid.trim().isEmpty() && uid.length()<=128 && ids.add(uid),
                        "知情成员编号无效");
            }
            to=Collections.unmodifiableSet(ids);
            require(SELF.equals(scope) ? ids.isEmpty() :
                    group ? (PERSON.equals(scope) || ROOM.equals(scope)) && !ids.isEmpty()
                          : SOLO.equals(scope) && ids.isEmpty(), "请选择知情范围");
            require(Arrays.asList(KINDS).contains(kind),"未知的剧情类型");
            subject=field("subject",60);
            state=field("state",20);
            holder=field("holder",128);
            place=field("place",60);
            by=field("by",128);
            via=field("via",80);
            gate=field("gate",80);
            outcome=field("outcome",20);
            require(gate.isEmpty()==outcome.isEmpty() && (gate.isEmpty() || SCENE.equals(kind)), "场景条件无效");
            due=PlotTime.parse(field("due",32),field("hour",16));
            until=PlotTime.parse(field("endDay",32),field("endTime",16));
            require(until==PlotTime.NONE || SCENE.equals(kind) && due.comparable(until)
                    && due.compareTo(until)<0 && !(due.day.equals(until.day) && due.time.isEmpty() && until.time.equals("00:00")),
                    "结束时间需要晚于开始时间，日期格式请保持一致");
            actor=field("actor",128);
            horizon=field("horizon",16);
            priority=field("priority",8);
            blocker=field("blocker",100);
            if (record() && PLAN.equals(kind)) {
                require(group ? !actor.isEmpty() && (SELF.equals(scope) || to.contains(actor)) : actor.equals("lead"),
                        "请选择计划所属角色，并将本人加入知情范围");
                require(Arrays.asList(GOALS).contains(horizon) && Arrays.asList(PRIORITIES).contains(priority),
                        "请选择计划类别和优先级");
                require(!"日程".equals(horizon) || due!=PlotTime.NONE,"日程需要指定日期");
            } else require(actor.isEmpty() && horizon.isEmpty() && priority.isEmpty() && blocker.isEmpty(),
                    "只有亲历的计划可包含角色、类别、优先级和阻碍");
            if (record()) {
                require(Arrays.asList(states(kind)).contains(state),"请选择剧情进展");
                require(by.isEmpty() && via.isEmpty(),"亲历记录不能包含转述人");
                require(!SCENE.equals(kind) || due!=PlotTime.NONE,"场景变化需要指定日期");
                require(SCENE.equals(kind) || PROMISE.equals(kind) || PLAN.equals(kind) || due==PlotTime.NONE,"此类型不支持排期");
                if (ITEM.equals(kind)) {
                    require(!subject.isEmpty(),"请填写物品名称");
                    if ("存放".equals(state)) require(!place.isEmpty(),"请填写存放地点");
                }
                require(holder.isEmpty() || ITEM.equals(kind) && "持有".equals(state),"物品持有人无效");
                require(place.isEmpty() || ITEM.equals(kind) && "存放".equals(state),"物品存放地点无效");
            } else {
                require(group && !SCENE.equals(kind) && !SELF.equals(scope)
                        && (RELAY.equals(mode) || DOUBT.equals(mode) || CLARIFY.equals(mode)), "无法转述此记录");
                require(by.isEmpty()==via.isEmpty() && subject.isEmpty() && state.isEmpty()
                        && holder.isEmpty() && place.isEmpty() && due==PlotTime.NONE,"转述只可包含接收人听到的话");
                require(by.isEmpty() || !PERSON.equals(scope) || !to.contains(by),"不能转告自己");
            }
        }

        private String field(String key,int max) throws JSONException {
            if (!data.has(key)) return "";
            require(data.get(key) instanceof String,"剧情字段格式异常");
            String value=data.getString(key).trim();
            require(value.length()<=max, "剧情字段过长");
            return value;
        }

        private String required(String key,int max) throws JSONException {
            String value=field(key,max);
            require(!value.isEmpty(),"请填写剧情内容");
            return value;
        }

        String digest() { return DiarySource.hash(data.toString()); }
        boolean record() { return RECORD.equals(mode); }
        boolean root() { return id.equals(track); }
        boolean pending() {
            return "待兑现".equals(state) || record() && PLAN.equals(kind) && !closed();
        }
        boolean closed() {
            if (!record()) return false;
            switch (state) {
                case "已完成": case "已完结": case "已放弃": case "已兑现":
                case "已失约": case "已取消": case "已消耗": case "已推翻": return true;
                default: return false;
            }
        }
        // End points are exclusive. If the ending hour is unknown on the
        // relevant day, there is no evidence that this scene is still active.
        boolean inWindow(PlotTime now) {
            return due.reached(now) && (until==PlotTime.NONE || PlotTime.FUTURE.equals(until.status(now)));
        }

        String timestamp() { return (day+" "+time).trim(); }

        boolean visible(Collection<String> viewers,String direct) {
            if (viewers==null) return SOLO.equals(scope) && direct.isEmpty();
            if (viewers.isEmpty() || !to.containsAll(viewers)) return false;
            if (direct.isEmpty()) return ROOM.equals(scope);
            return viewers.size()==1 && viewers.contains(direct) && to.contains(direct);
        }

        boolean matches(JSONObject message) {
            if (!fingerprint(message).equals(ChatApi.string(data,"proof"))) return false;
            if (SELF.equals(scope)) return true;
            if (SOLO.equals(scope))
                return !message.has("privateTo") && !message.has("audience") && !message.optBoolean("limitedAudience");
            String direct=PERSON.equals(scope) && to.size()==1 ? to.iterator().next() : "";
            if (!SceneAccess.visible(message,to,direct)) return false;
            if (!record()) {
                if (by.isEmpty()) return "user".equals(DiarySource.speakerRole(message));
                return by.equals(ChatApi.string(message,"speakerId"));
            }
            return true;
        }
    }

    private final LinkedHashMap<String,Entry> entries=new LinkedHashMap<>();
    private final LinkedHashMap<String,List<Entry>> tracks=new LinkedHashMap<>();
    private final Set<String> paused=new HashSet<>();
    final boolean group;

    PlotJournal(String raw,boolean group) throws JSONException {
        this.group=group;
        if (raw.isEmpty()) return;
        require(raw.length()<=MAX_LENGTH,"剧情簿过大，请精简旧记录");
        JSONTokener input=new JSONTokener(raw);
        JSONObject book=new JSONObject(input);
        require(input.nextClean()==0 && book.getInt("version")==1,"剧情簿版本不受支持");
        JSONArray list=book.getJSONArray("entries");
        require(list.length()<=LIMIT,"剧情簿最多记录 "+LIMIT+" 次变化");
        int last=0;
        for (int i=0;i<list.length();i++) {
            Entry entry=new Entry(list.getJSONObject(i),group);
            require(entry.at>=last,"剧情顺序无效");
            last=entry.at;
            add(entry);
        }
        JSONArray skip=book.getJSONArray("paused");
        for (int i=0;i<skip.length();i++) {
            String track=skip.getString(i);
            require(tracks.containsKey(track),"停用的剧情不存在");
            paused.add(track);
        }
    }

    private static void require(boolean ok, String reason) throws JSONException {
        if (!ok) throw new JSONException(reason);
    }

    private void add(Entry e) throws JSONException {
        require(!entries.containsKey(e.id),"剧情记录编号重复");
        if (e.root()) {
            require(e.record(),"转述缺少原事件");
            if (!e.gate.isEmpty()) {
                Entry prerequisite=entries.get(e.gate);
                require(prerequisite!=null && prerequisite.root() && !SCENE.equals(prerequisite.kind)
                        && Arrays.asList(states(prerequisite.kind)).contains(e.outcome),"找不到场景依赖的进展");
            }
            tracks.put(e.id,new ArrayList<>());
        } else {
            List<Entry> chain=tracks.get(e.track);
            require(chain!=null && e.kind.equals(chain.get(0).kind) && !SCENE.equals(e.kind),"剧情来源无效");
            if (e.record() && PLAN.equals(e.kind))
                require(chain.get(0).actor.equals(e.actor),"不能更换计划所属角色");
            if (!e.by.isEmpty()) {
                Entry source=entries.get(e.via);
                require(source!=null && source.track.equals(e.track) && source.to.contains(e.by),"转述人不知情");
            }
        }
        entries.put(e.id,e);
        tracks.get(e.track).add(e);
    }

    Collection<Entry> all() { return Collections.unmodifiableCollection(entries.values()); }
    Collection<String> tracks() { return Collections.unmodifiableSet(tracks.keySet()); }
    Entry get(String id) { return entries.get(id); }
    List<Entry> changes(String track) { return Collections.unmodifiableList(tracks.get(track)); }
    boolean paused(String track) { return paused.contains(track); }
    int size() { return entries.size(); }

    // The disk format is deliberately independent of the UI. Always validate a
    // detached candidate before replacing an existing archive.
    private JSONObject copy(int before,String removeTrack,String removeEvent,String toggle) {
        JSONArray list=new JSONArray(), skipped=new JSONArray();
        for (Entry e:entries.values()) {
            if (e.at>=before || e.track.equals(removeTrack) || e.id.equals(removeEvent)
                    || !removeTrack.isEmpty() && removeTrack.equals(e.gate)) continue;
            list.put(e.data);
            if (e.root() && paused(e.id)!=e.id.equals(toggle)) skipped.put(e.id);
        }
        JSONObject result=put(new JSONObject(),"version",1);
        put(result,"entries",list);
        return put(result,"paused",skipped);
    }

    String prefix(int end) { return copy(end,"","","").toString(); }
    String toggle(String track) { return copy(Integer.MAX_VALUE,"","",track).toString(); }
    String delete(String track) { return copy(Integer.MAX_VALUE,track,"","").toString(); }
    int dependents(String track) {
        int n=0;
        for (Entry e:all()) if (track.equals(e.gate)) n++;
        return n;
    }
    String undo(String track) {
        List<Entry> chain=changes(track);
        return chain.size()==1?delete(track):copy(Integer.MAX_VALUE,"",chain.get(chain.size()-1).id,"").toString();
    }

    /** Changing the final reply may change its number of bubbles. Move the
     * time of recording with the turn, never the original evidence index. */
    String afterChoice(int player,int end) throws JSONException {
        JSONObject result=copy(Integer.MAX_VALUE,"","","");
        JSONArray list=result.getJSONArray("entries");
        boolean changed=false;
        int i=0;
        for (Entry e:entries.values()) {
            if (e.at>player+1 && e.at!=end) {
                JSONObject next=new JSONObject(e.data.toString());
                next.put("at",end);
                // This original belongs to another variant. Appending a new
                // turn with identical text at that index must not reactivate it.
                if (e.line>=end) next.put("outsideTurn",true);
                else next.remove("outsideTurn");
                list.put(i,next);
                changed=true;
            }
            i++;
        }
        if (!changed) return null;
        String raw=result.toString();
        new PlotJournal(raw,group);
        return raw;
    }

    String append(Draft draft, String track, List<JSONObject> rows) throws JSONException {
        JSONObject next=copy(Integer.MAX_VALUE,"","","");
        JSONObject value=draft.freeze(track,rows.size());
        Entry e=new Entry(value,group);
        if (e.line>=0) require(e.matches(rows.get(e.line)),"原话已变化或超出了原话的知情范围");
        next.getJSONArray("entries").put(value);
        String raw=next.toString();
        new PlotJournal(raw,group);
        return raw;
    }

    // A name, a recoloured bubble, and a favourite are not identity. Bind the
    // selected wording and its actual audience, never unselected alternatives.
    static String fingerprint(JSONObject line) {
        JSONArray fields=new JSONArray();
        for (String key:new String[]{"who","role","name","speakerId","content","privateTo","audience","limitedAudience"})
            fields.put(line.opt(key));
        return DiarySource.hash(fields.toString());
    }
}
