package com.cos.common;

/**
 * Check several lists of literal phrases in one traversal. Each hit sets the
 * bit for its list. Buckets are only an accelerator: match whole phrases even
 * when the first characters collide, and keep overlaps across groups.
 */
final class LiteralGroups {
    private static final class Word {
        final String text;
        final int mask;
        final Word next;
        Word(String text,int mask,Word next) {
            this.text=text;
            this.mask=mask;
            this.next=next;
        }
    }
    private final Word[] buckets=new Word[256];

    LiteralGroups(String... lists) {
        if (lists.length>32) throw new IllegalArgumentException("too many groups");
        for (int i=0;i<lists.length;i++) {
            for (String word:lists[i].split("\\|",-1)) {
                if (word.isEmpty()) throw new IllegalArgumentException("empty literal");
                int key=word.charAt(0)&255;
                buckets[key]=new Word(word,1<<i,buckets[key]);
            }
        }
    }

    int find(String text) {
        int result=0;
        for (int i=0;i<text.length();i++) {
            for (Word word=buckets[text.charAt(i)&255];word!=null;word=word.next)
                if ((result&word.mask)==0 && text.startsWith(word.text,i)) result|=word.mask;
        }
        return result;
    }
}
