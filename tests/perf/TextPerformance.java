package com.cos.common;

import java.util.Arrays;
import java.util.function.Supplier;

/** Adversarial but valid text. Keep extremes separate from normal chat timings. */
public final class TextPerformance {
    private static void run(String name,int count,String expected,Supplier<String> body) {
        long[] values=new long[count];
        for (int i=0;i<count;i++) {
            long t=System.nanoTime();
            String output=body.get();
            values[i]=System.nanoTime()-t;
            if (!output.equals(expected)) throw new AssertionError(name);
        }
        System.out.print("BENCH "+name+" n="+expected.length()+" us=");
        for (long n:values) System.out.print(n/1000+",");
        Arrays.sort(values);
        System.out.println(" median_us="+values[count/2]/1000+" p95_us="+values[(int)Math.ceil(count*.95)-1]/1000);
    }
    public static void main(String[] args) {
        int count=Integer.parseInt(args[0]);
        for (int i=0;i<500;i++) {
            ChatFlow.merge("雨停了。天亮了。","天亮了。出发吧。");
            ContextFilter.sanitizeForContext("行，我认。好。",1);
        }
        String a="雨".repeat(32767)+"停",b="雨".repeat(32767)+"晴";
        run("resumeRepeated",count,a+b,()->ChatFlow.merge(a,b));
        String formatted="车站"+" ".repeat(10000)+"有人。";
        run("formatSpaces",count,formatted,()->ContextFilter.sanitizeForContext(formatted,1));
        String normal="行，我认。好。".repeat(1000);
        run("formatSentences",count,"好。".repeat(1000),()->ContextFilter.sanitizeForContext(normal,1));
    }
}
