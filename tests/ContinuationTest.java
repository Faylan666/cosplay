package com.cos.common;

import java.util.Random;

/** Preserve the existing three-code-unit rule, including repeated text and Unicode boundaries. */
public final class ContinuationTest {
    private static String reference(String before,String next) {
        if (before.isEmpty() || next.startsWith(before)) return next;
        for (int n=Math.min(before.length(),next.length());n>=3;n--)
            if (before.regionMatches(before.length()-n,next,0,n)) return before+next.substring(n);
        return before+next;
    }

    private static String random(Random random,int count) {
        StringBuilder out=new StringBuilder();
        String[] alphabet={"a","a","b","C","木","🌙","\n","吧。","é","🧑‍🚀"};
        for (int i=0;i<count;i++) out.append(alphabet[random.nextInt(alphabet.length)]);
        return out.toString();
    }

    private static void test(String a,String b) {
        if (!reference(a,b).equals(ChatFlow.merge(a,b))) throw new AssertionError(a+" / "+b);
    }

    public static void main(String[] args) {
        Random rng=new Random(831);
        for (int i=0;i<20000;i++) {
            String a=random(rng,rng.nextInt(80));
            String b=random(rng,rng.nextInt(65));
            test(a,a.substring(rng.nextInt(a.length()+1))+b);
            test(a,b);
        }
        for (int i=0;i<100;i++) for (int j=0;j<100;j++)
            test("雨".repeat(i)+"晴","雨".repeat(j)+"晴了");
        String saved="哈".repeat(65535)+"好";
        String continued="哈".repeat(65535)+"啊";
        if (!ChatFlow.merge(saved,continued).equals(saved+continued)) throw new AssertionError("near overlap");
        String aligned="先说"+" ".repeat(65000)+"继续。";
        if (!ContextFilter.sanitizeForContext(aligned,1).equals(aligned)) throw new AssertionError("spacing");
        System.out.println("PASS 50000 continuation comparisons, long near-matches and interior spacing");
    }
}
