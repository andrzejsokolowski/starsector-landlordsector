package landlordsector;

import java.awt.Color;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.impl.campaign.intel.MessageIntel;
import com.fs.starfarer.api.util.Misc;

/**
 * Messages: one line in the fleet log, or for big news a message in the intel screen instead (it shows in the
 * corner like a line). The event part of
 * a line is colored (red for bad, green for good) and the home's name stays plain, as Andrzej asked:
 * "(red) Burglars broke into (red end) Leafy Cottage on Jangala".
 */
public final class Notify {

    private Notify() {
    }

    public static Color color(Boolean good) {
        if (good == null) return Misc.getTextColor();
        return good ? Misc.getPositiveHighlightColor() : Misc.getNegativeHighlightColor();
    }

    /**
     * One line in the fleet log. The game colors nothing when the highlighted words end in a space (2.13.0), so
     * they are trimmed here, in the intel message and in {@code Canvas.wrapped}.
     *
     * @param colored the start of the text drawn in the good or bad color, or null for the whole line
     */
    public static void line(String text, Boolean good, String colored) {
        try {
            if (colored == null || colored.isEmpty() || !text.startsWith(colored) || good == null) {
                Global.getSector().getCampaignUI().addMessage(text, color(good));
            } else {
                Global.getSector().getCampaignUI().addMessage(text, Misc.getTextColor(), colored.trim(), null, color(good),
                        null);
            }
        } catch (Throwable ignored) {
            // No campaign UI (title screen, tests): the home's log still has it.
        }
    }

    /** The part of an event text before the home's name: the part that is colored. */
    public static String coloredPart(String text, Property p) {
        String home = p.displayName();
        int at = text.indexOf(home);
        if (at <= 0) return text;
        return text.substring(0, at);
    }

    /**
     * News the player has to act on (a headhunter is back): the fleet log line plus a message in the intel
     * screen, with a sound.
     */
    public static void news(String text, String highlight, Boolean good) {
        // 0.7.2 (Andrzej): the intel message already shows in the corner, so no second plain line.
        Portfolio.get().news = true;
        try {
            MessageIntel msg = new MessageIntel(text, Misc.getTextColor(),
                    new String[] {highlight == null ? text : highlight}, color(good));
            msg.setIcon(Global.getSettings().getSpriteName("intel", "monthly_income_report"));
            msg.setSound("ui_intel_something_posted");
            Global.getSector().getCampaignUI().addMessage(msg);
        } catch (Throwable ignored) {
        }
    }

    /** A home's event: its log, the fleet log, and the intel screen when big. */
    public static void event(Property p, String text, boolean good, boolean big) {
        event(p, text, good, big, null, null);
    }

    /**
     * A home's event, with what the tenant says about it when {@code said} is not null: 'Vencel Tolstoy: "Try
     * kicking me out, haha."' under the event, in the home's log, the fleet log and the intel message.
     */
    public static void event(Property p, String text, Boolean good, boolean big, String who, String said) {
        event(p, text, good, big, who, said, null);
    }

    /** 2.13.0: the same, with what the event did ({@link Effects}) after its text. */
    public static void event(Property p, String text, Boolean good, boolean big, String who, String said,
            java.util.List<String> effects) {
        String colored = coloredPart(text, p);
        p.addLog(text, good, colored, effects);
        String quote = said == null || who == null ? null : who + ": \"" + said + "\"";
        if (quote != null) p.addLog(quote, null, "");
        // 0.7.2 (Andrzej): a big event's intel message already shows in the corner, so it gets no plain line too.
        if (!big) {
            line(text + Effects.after(effects), good, colored);
            if (quote != null) line(quote, null, null);
            return;
        }
        Portfolio.get().news = true;
        try {
            MessageIntel msg = new MessageIntel(text, Misc.getTextColor(), new String[] {colored.trim()},
                    color(good));
            if (effects != null) {
                for (String e : effects) {
                    msg.addLine(Effects.text(e), Misc.getTextColor(), new String[] {Effects.text(e)}, Effects.color(e));
                }
            }
            if (quote != null) msg.addLine(quote, Misc.getGrayColor(), new String[] {who}, Misc.getHighlightColor());
            msg.setIcon(Global.getSettings().getSpriteName("intel", "monthly_income_report"));
            Global.getSector().getCampaignUI().addMessage(msg);
        } catch (Throwable ignored) {
        }
    }
}
