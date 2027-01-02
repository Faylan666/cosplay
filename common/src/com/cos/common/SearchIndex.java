package com.cos.common;

import java.util.*;
import java.util.regex.*;

/**
 * Bounded, archive-local search accelerators. A hash is only evidence for
 * skipping a page. Final verification and UTF-16 offsets always use the
 * original visible body and the same Unicode matching rules as short chats.
 */
final class SearchIndex {
    private final Map<Integer,Page> pages=new HashMap<>();
    private final String player, main;
    private final Map<String,String> members;
    private int epoch;

    SearchIndex(String player,String main,Map<String,String> members) {
        this.player=player;
        this.main=main;
        this.members=members;
    }

    boolean matches(String player,String main,Map<String,String> members) {
        return this.player.equals(player) && this.main.equals(main) && Objects.equals(this.members,members);
    }

    static final class Terms {
        // Keep CJK pairs separate from ASCII trigrams. A run of page
        // numbers must not make a rare pair look present on every page.
        private static final int CJK=4096, ASCII=2048;
        static final int BYTES=(CJK+ASCII)/8;
        final BitSet bits;
        boolean complexCase;

        Terms() { this(new BitSet(CJK+ASCII),false); }
        Terms(BitSet bits,boolean complex) { this.bits=bits; complexCase=complex; }

        private static int ascii(char c) { return c>='A' && c<='Z' ? c+32 : c; }

        // Check individual Han characters as well as adjacent pairs. This
        // also handles the first character typed and mixed-language queries.
        private static boolean han(char c) { return c>=0x3400 && c<=0x9fff; }

        private static int key(String text,int i) {
            char a=text.charAt(i-1), b=text.charAt(i);
            if (han(a) && han(b))
                return (a*257+b)&(CJK-1);
            if (i<2 || a>127 || b>127 || text.charAt(i-2)>127) return -1;
            return CJK+((ascii(text.charAt(i-2))*961+ascii(a)*31+ascii(b))&(ASCII-1));
        }

        void add(String body) {
            for (int i=0;i<body.length();i++) {
                char c=body.charAt(i);
                // ICU may fold non-ASCII characters into ASCII. Only prune
                // ASCII trigrams when the page cannot have such a mapping.
                if (han(c)) bits.set(c&(CJK-1));
                else if (c>127 && !(c>=0x3000 && c<=0x303f
                        || c>=0xff01 && c<=0xff0f || c>=0xff1a && c<=0xff20
                        || Character.isSurrogate(c))) complexCase=true;
                if (i==0) continue;
                int k=key(body,i);
                if (k>=0) bits.set(k);
            }
        }

        boolean possible(String query) {
            for (int i=0;i<query.length();i++) {
                char c=query.charAt(i);
                if (han(c) && !bits.get(c&(CJK-1))) return false;
                if (i==0 || complexCase && c<128) continue;
                int k=key(query,i);
                if (k>=0 && !bits.get(k)) return false;
            }
            return true;
        }

    }

    static final class Page {
        final Map<String,Long> speakers=new LinkedHashMap<>();
        final Terms terms;
        final boolean collectTerms;
        private long stars;

        Page() { this(null); }
        Page(HistoryPages.Summary source) {
            collectTerms=source==null;
            terms=collectTerms ? new Terms() : source.terms;
        }

        boolean possible(String query) { return terms.possible(query); }
        void add(String body,String speaker) { add(body,speaker,false,0); }

        void add(String body,String speaker,boolean favorite,int bit) {
            Long old=speakers.get(speaker);
            speakers.put(speaker,(old==null?0:old) | (1L<<bit));
            if (favorite) stars|=1L<<bit;
            if (collectTerms) terms.add(body);
        }

        long candidates(String name,boolean favorites) {
            Long positions=name==null ? Long.valueOf((1L<<PagedChat.PAGE)-1) : speakers.get(name);
            if (positions==null) return 0;
            return favorites ? positions & stars : positions;
        }
    }

    static final class Matches {
        private long[] positions=new long[32];
        private int[] widths;
        final int width;
        int size;
        Matches(int width) { this.width=width; }
        void add(int index,int offset,int length) {
            if (size==positions.length) {
                positions=Arrays.copyOf(positions,size*2);
                if (widths!=null) widths=Arrays.copyOf(widths,size*2);
            }
            positions[size]=((long)index<<32) | (offset&0xffffffffL);
            if (length!=width) {
                if (widths==null) widths=new int[positions.length];
                widths[size]=length;
            }
            size++;
        }
        int index(int i) { return (int)(positions[i]>>>32); }
        int offset(int i) { return (int)positions[i]; }
        int length(int i) { return widths==null || widths[i]==0 ? width : widths[i]; }
    }

    synchronized int revision() { return epoch; }

    synchronized void changed(int from,boolean suffix) {
        epoch++;
        if (!suffix) pages.remove(from/PagedChat.PAGE);
        else {
            Iterator<Integer> it=pages.keySet().iterator();
            while (it.hasNext()) if (it.next()>=from/PagedChat.PAGE) it.remove();
        }
    }

    private synchronized Page get(int number) { return pages.get(number); }

    private synchronized void complete(int number,Page page,int revision) {
        if (epoch!=revision || pages.size()>=HistoryPages.MAX_PAGES || page.speakers.size()>24) return;
        for (String label:page.speakers.keySet()) if (label.length()>160) return;
        pages.put(number,page);
    }

    ChatSearch.Row row(PagedChat rows,int i) {
        return new ChatSearch.Row(rows.get(i),i+1,player,main,members!=null,members);
    }

    Matches find(PagedChat rows,String keyword,String name,boolean favorites,Set<String> names,int revision) {
        Matches hits=new Matches(keyword.length());
        // Han-only literals have no case folds. The String operation returns
        // the same UTF-16 offset and avoids a regex call for every candidate.
        boolean literal=true;
        for (int i=0;i<keyword.length();i++) if (!Terms.han(keyword.charAt(i))) { literal=false; break; }
        Matcher matcher=literal ? null : Pattern.compile(keyword,
                Pattern.LITERAL | Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE).matcher("");
        for (int end=rows.size();end>0;) {
            if (Thread.currentThread().isInterrupted() || revision()!=revision) return hits;
            int page=(end-1)/PagedChat.PAGE, first=page*PagedChat.PAGE;
            Page saved=get(page);
            HistoryPages.Summary info=saved==null ? rows.summary(first) : null;
            if (saved==null && info==null && end-first==PagedChat.PAGE) {
                // A legacy archive builds the same hints as pages are read.
                rows.get(first);
                info=rows.summary(first);
            }
            if (saved!=null || info!=null && names==null && name==null) {
                if (names!=null) names.addAll(saved.speakers.keySet());
                long bits=saved!=null ? saved.candidates(name,favorites) : favorites ? info.stars : HistoryPages.FULL;
                Terms terms=saved!=null ? saved.terms : info.terms;
                if (bits!=0 && terms.possible(keyword)) {
                    String[] bodies=keyword.isEmpty() ? null : rows.searchBodies(first);
                    while (bits!=0) {
                        int bit=63-Long.numberOfLeadingZeros(bits);
                        int i=first+bit;
                        if (keyword.isEmpty()) hits.add(i,0,0);
                        else match(hits,matcher,keyword,bodies==null ?
                                ChatApi.string(rows.get(i),"content") : bodies[bit],i);
                        bits^=1L<<bit;
                    }
                }
            } else {
                Page building=new Page(info);
                for (int i=end-1;i>=first;i--) {
                    if (Thread.currentThread().isInterrupted()) return hits;
                    ChatSearch.Row row=row(rows,i);
                    building.add(row.body,row.speaker,row.favorite,i-first);
                    if (favorites && !row.favorite || name!=null && !name.equals(row.speaker)) continue;
                    match(hits,matcher,keyword,row.body,i);
                }
                if (names!=null) names.addAll(building.speakers.keySet());
                if (end-first==PagedChat.PAGE) complete(page,building,revision);
            }
            end=first;
        }
        rows.flushHints();
        return hits;
    }

    private static void match(Matches hits,Matcher pattern,String keyword,String text,int index) {
        if (pattern==null) {
            int offset=text.indexOf(keyword);
            if (offset>=0) hits.add(index,offset,keyword.length());
        } else if (pattern.reset(text).find()) {
            hits.add(index,pattern.start(),pattern.end()-pattern.start());
        }
    }
}
