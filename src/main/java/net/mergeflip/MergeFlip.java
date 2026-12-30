package net.mergeflip;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.resources.Identifier;

public final class MergeFlip implements ClientModInitializer {
    private record Flip(String name, double buy, double sell) {
        double profit() { return sell - buy; }
    }

    private static final Path WATCH_FILE = FabricLoader.getInstance().getConfigDir().resolve("mergeflip.txt");
    private static final Scanner scanner = new Scanner();
    private static final TreeSet<String> watched = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
    private static List<Flip> flips = new ArrayList<>();
    private static long scannedAt;
    private static boolean overlay = true;
    private static int autoMinutes, minProfit = 1, autoTicks;

    @Override
    public void onInitializeClient() {
        load();
        ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            scanner.tick(mc);
            if (mc.player == null) {
                autoMinutes = 0;   // turns auto off when you leave the server
                return;
            }
            if (autoMinutes > 0 && !scanner.busy() && ++autoTicks >= autoMinutes * 1200
                    && mc.gui.screen() == null) {
                autoTicks = 0;
                scanner.start(mc);
            }
        });

        HudElementRegistry.addLast(Identifier.fromNamespaceAndPath("mergeflip", "overlay"),
                (graphics, delta) -> draw(graphics));

        ClientCommandRegistrationCallback.EVENT.register((dispatcher, access) -> dispatcher.register(
                ClientCommands.literal("flip")
                        .then(ClientCommands.literal("scan").executes(c -> {
                            scanner.start(Minecraft.getInstance());
                            return 1;
                        }))
                        .then(ClientCommands.literal("stop").executes(c -> {
                            autoMinutes = 0;
                            scanner.stop(Minecraft.getInstance(), "you stopped it.");
                            Scanner.say(Minecraft.getInstance(), "Auto scan off.");
                            return 1;
                        }))
                        .then(ClientCommands.literal("auto")
                                .then(ClientCommands.argument("minutes", IntegerArgumentType.integer(2, 120))
                                        .executes(c -> {
                                            autoMinutes = IntegerArgumentType.getInteger(c, "minutes");
                                            autoTicks = 0;
                                            scanner.start(Minecraft.getInstance());
                                            return 1;
                                        })))
                        .then(ClientCommands.literal("min")
                                .then(ClientCommands.argument("profit", IntegerArgumentType.integer(0))
                                        .executes(c -> {
                                            minProfit = IntegerArgumentType.getInteger(c, "profit");
                                            return 1;
                                        })))
                        .then(ClientCommands.literal("hide").executes(c -> {
                            overlay = !overlay;
                            return 1;
                        }))
                        .then(ClientCommands.literal("watch")
                                .then(ClientCommands.argument("item", StringArgumentType.greedyString())
                                        .executes(c -> {
                                            watched.add(StringArgumentType.getString(c, "item"));
                                            save();
                                            return 1;
                                        })))
                        .then(ClientCommands.literal("unwatch")
                                .then(ClientCommands.argument("item", StringArgumentType.greedyString())
                                        .executes(c -> {
                                            watched.remove(StringArgumentType.getString(c, "item"));
                                            save();
                                            return 1;
                                        })))));
    }

    static void results(Minecraft mc, Map<String, Double> buy, Map<String, Double> sell) {
        List<Flip> found = new ArrayList<>();
        buy.forEach((name, price) -> {
            Double order = sell.get(name);
            if (order != null) found.add(new Flip(name, price, order));
        });
        found.sort(Comparator.comparingDouble(Flip::profit).reversed());
        flips = found;
        scannedAt = System.currentTimeMillis();

        long good = found.stream().filter(f -> f.profit() >= Math.max(minProfit, 0.01)).count();
        Scanner.say(mc, "Scan done: " + buy.size() + " listings, " + sell.size() + " orders, "
                + good + " possible flips.");
    }

    private static void draw(GuiGraphicsExtractor graphics) {
        if (!overlay || scannedAt == 0) return;
        var font = Minecraft.getInstance().font;
        long age = (System.currentTimeMillis() - scannedAt) / 60000;
        int y = 6;
        graphics.text(font, "Flips (scanned " + age + "m ago)", 6, y, 0xFFFFFF55);

        int shown = 0;
        for (Flip f : flips) {
            if (shown == 8 || f.profit() < Math.max(minProfit, 0.01)) break;
            y += 10;
            graphics.text(font, line(f), 6, y, 0xFF55FF55);
            shown++;
        }
        if (shown == 0) graphics.text(font, "None found", 6, y += 10, 0xFFAAAAAA);

        if (watched.isEmpty()) return;
        y += 14;
        graphics.text(font, "Watching", 6, y, 0xFFFFFF55);
        for (String name : watched) {
            y += 10;
            String text = name + ": not in both menus";
            for (Flip f : flips) {
                if (f.name().equalsIgnoreCase(name)) text = line(f);
            }
            graphics.text(font, text, 6, y, 0xFFFFFFFF);
        }
    }

    private static String line(Flip f) {
        String sign = f.profit() < 0 ? "-" : "+";
        return f.name() + ": buy " + Prices.format(f.buy()) + " > order " + Prices.format(f.sell())
                + " (" + sign + Prices.format(Math.abs(f.profit())) + " each)";
    }

    private static void load() {
        try {
            if (Files.exists(WATCH_FILE)) watched.addAll(Files.readAllLines(WATCH_FILE));
        } catch (IOException e) {
            System.err.println("mergeflip: could not read watch list: " + e);
        }
    }

    private static void save() {
        try {
            Files.write(WATCH_FILE, watched);
        } catch (IOException e) {
            System.err.println("mergeflip: could not save watch list: " + e);
        }
    }
}
