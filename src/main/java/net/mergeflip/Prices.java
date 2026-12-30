package net.mergeflip;

import java.util.List;
import java.util.OptionalDouble;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Reads prices from tooltip text. No Minecraft imports, so it can be tested on its own. */
public final class Prices {
    private static final Pattern MONEY = Pattern.compile("\\$\\s?([0-9][0-9,]*(?:\\.[0-9]+)?)([kmbtqKMBTQ])?");

    private Prices() {}

    private static OptionalDouble first(String line) {
        Matcher m = MONEY.matcher(line);
        if (!m.find()) return OptionalDouble.empty();
        double value = Double.parseDouble(m.group(1).replace(",", ""));
        String suffix = m.group(2) == null ? "" : m.group(2).toLowerCase();
        double scale = switch (suffix) {
            case "k" -> 1e3;
            case "m" -> 1e6;
            case "b" -> 1e9;
            case "t" -> 1e12;
            case "q" -> 1e15;
            default -> 1;
        };
        return OptionalDouble.of(value * scale);
    }

    /** Cheapest price in the /ah menu, e.g. "$0.75 to $9.9q each, cheapest first". */
    public static OptionalDouble cheapest(List<String> lore) {
        for (String line : lore) {
            if (line.contains("each")) return first(line);
        }
        return OptionalDouble.empty();
    }

    /** Best order in the /order menu, e.g. "Best order pays $1.6b each". */
    public static OptionalDouble bestOrder(List<String> lore) {
        for (String line : lore) {
            if (line.contains("Best order pays")) return first(line);
        }
        return OptionalDouble.empty();
    }

    public static String format(double v) {
        String[] units = {"", "k", "m", "b", "t", "q"};
        int i = 0;
        while (Math.abs(v) >= 1000 && i < units.length - 1) {
            v /= 1000;
            i++;
        }
        String text = String.format(java.util.Locale.ROOT, "%.2f", v).replaceAll("\\.?0+$", "");
        return "$" + text + units[i];
    }
}
