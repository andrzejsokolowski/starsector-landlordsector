package landlordsector;

import java.awt.Color;
import java.util.ArrayList;
import java.util.List;

/**
 * 2.13.0 (the author, 2026-12-25: "Explain what events actually did ... So what? What is the effect?"): what an event
 * changed, in short words. One effect is a string: its sign ("+" good, "-" bad, " " neither), then its text.
 */
public final class Effects {

    private Effects() {
    }

    /** "Decor +2", "Condition -1.5%": nothing when the change rounds to 0. */
    public static void number(List<String> out, String name, float change, String unit) {
        float v = Math.round(change * 10f) / 10f;
        if (v == 0f) return;
        String n = v == Math.rint(v) ? String.valueOf((int) v) : String.valueOf(v);
        out.add((v > 0f ? "+" : "-") + name + " " + (v > 0f ? "+" : "") + n + unit);
    }

    public static void add(List<String> out, Boolean good, String text) {
        out.add((good == null ? " " : (good ? "+" : "-")) + text);
    }

    public static Boolean good(String effect) {
        return effect.startsWith("+") ? Boolean.TRUE : (effect.startsWith("-") ? Boolean.FALSE : null);
    }

    public static Color color(String effect) {
        return Notify.color(good(effect));
    }

    public static String text(String effect) {
        return effect.substring(1);
    }

    /** All of them in one line: "Happiness -3, Condition -3%", or "" when there are none. */
    public static String line(List<String> effects) {
        if (effects == null || effects.isEmpty()) return "";
        List<String> words = new ArrayList<>();
        for (String e : effects) words.add(text(e));
        return String.join(", ", words);
    }

    /** The line behind an event's text: " (Happiness -3, Condition -3%)", or "". */
    public static String after(List<String> effects) {
        String s = line(effects);
        return s.isEmpty() ? "" : " (" + s + ")";
    }

    public static boolean anyBad(List<String> effects) {
        for (String e : effects) if (e.startsWith("-")) return true;
        return false;
    }
}
