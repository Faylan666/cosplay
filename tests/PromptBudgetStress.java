import com.cos.common.PromptBudget;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

/** Run with -Xmx192m. Each field has distinct markers at the start, middle and end. */
public class PromptBudgetStress {
    private static String field(int i, int size) {
        StringBuilder b = new StringBuilder(size + 50).append("开头").append(i);
        while (b.length() < size / 2) b.append("松林里薄雾弥漫。");
        b.append("琉璃兔线索").append(i);
        while (b.length() < size) b.append("屋里飘来琴声。");
        return b.append("末尾").append(i).toString();
    }

    public static void main(String[] args) {
        for (int size : new int[]{100000, 1000000}) {
            for (int fields : new int[]{4, 9}) {
                for (int mode = 0; mode < 4; mode++) {
                    String[] data = new String[fields];
                    for (int i = 0; i < fields; i++) {
                        boolean large = mode == 3 || (mode == 2 ? i >= 3 : i == mode);
                        data[i] = field(i, large ? size : 100);
                    }
                    String[] original = data.clone();
                    String[] fit = PromptBudget.fit("琉璃兔线索在哪里", data);
                    int total = 0;
                    for (int i = 0; i < fields; i++) {
                        total += fit[i].length();
                        if (!fit[i].startsWith("开头"+i) || !fit[i].contains("琉璃兔线索"+i)
                                || !fit[i].endsWith("末尾"+i) || !StandardCharsets.UTF_8.newEncoder().canEncode(fit[i]))
                            throw new AssertionError("lost marker in field " + i);
                    }
                    if (total > PromptBudget.LIMIT || !Arrays.equals(original, data))
                        throw new AssertionError("budget exceeded or original changed");
                    System.out.println("PASS field size " + size + ", fields " + fields + ", mode " + mode + ", kept " + total);
                }
            }
        }
    }
}
