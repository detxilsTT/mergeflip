package net.mergeflip;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemLore;

/** Opens /ah then /order, reads each page, and only ever clicks the next page arrow. */
public final class Scanner {
    private static final int ITEM_SLOTS = 45;   // top five rows
    private static final int NEXT_SLOT = 53;    // bottom right arrow
    private static final int STABLE_TICKS = 10;
    private static final int TIMEOUT_TICKS = 100;
    private static final int MAX_PAGES = 50;

    private enum State { IDLE, START, OPENING, READING, TURNING }

    private State state = State.IDLE;
    private boolean orders;          // false = /ah, true = /order
    private int ticks, stable, closedTicks, page;
    private String lastSignature = "", donePage = "";

    private final Map<String, Double> buy = new HashMap<>();
    private final Map<String, Double> sell = new HashMap<>();

    public boolean busy() { return state != State.IDLE; }

    public void start(Minecraft mc) {
        if (busy()) return;
        buy.clear();
        sell.clear();
        orders = false;
        go(State.START);
    }

    public void stop(Minecraft mc, String why) {
        if (!busy()) return;
        go(State.IDLE);
        say(mc, "Scan stopped: " + why);
    }

    private void go(State next) {
        state = next;
        ticks = 0;
        stable = 0;
        closedTicks = 0;
        lastSignature = "";
    }

    public void tick(Minecraft mc) {
        if (!busy()) return;
        if (mc.player == null || mc.gameMode == null) {
            state = State.IDLE;
            return;
        }
        ticks++;
        Screen screen = mc.gui.screen();

        if (state == State.START) {
            // Waits until you have no menu or chat open.
            if (screen == null && ticks > 10) {
                mc.player.connection.sendCommand(orders ? "order" : "ah");
                page = 1;
                donePage = "";
                go(State.OPENING);
            }
            return;
        }

        if (screen == null) {
            if (++closedTicks > 20 || ticks > TIMEOUT_TICKS) stop(mc, "the menu closed or never opened.");
            return;
        }
        closedTicks = 0;

        String title = orders ? "Order" : "Shop";
        if (!(screen instanceof AbstractContainerScreen<?> container)
                || !screen.getTitle().getString().startsWith(title)) {
            stop(mc, "unexpected menu \"" + screen.getTitle().getString() + "\".");
            return;
        }

        AbstractContainerMenu menu = container.getMenu();
        if (menu.slots.size() < 54 + 36) {
            stop(mc, "the menu is not the size I expected.");
            return;
        }

        String signature = signature(menu);
        stable = signature.equals(lastSignature) ? stable + 1 : 0;
        lastSignature = signature;

        boolean newPage = !signature.isEmpty() && !signature.equals(donePage);
        if (newPage && stable >= STABLE_TICKS) {
            read(menu);
            donePage = signature;
            if (page < MAX_PAGES && menu.slots.get(NEXT_SLOT).getItem().is(Items.ARROW)) {
                mc.gameMode.handleContainerInput(menu.containerId, NEXT_SLOT, 0, ContainerInput.PICKUP, mc.player);
                page++;
                go(State.TURNING);
            } else {
                finishMenu(mc);
            }
        } else if (ticks > TIMEOUT_TICKS) {
            if (state == State.TURNING) finishMenu(mc);   // arrow did nothing: last page
            else stop(mc, "the menu took too long to load.");
        }
    }

    private void finishMenu(Minecraft mc) {
        mc.player.closeContainer();
        if (!orders) {
            orders = true;
            go(State.START);
            return;
        }
        go(State.IDLE);
        MergeFlip.results(mc, buy, sell);
    }

    private static List<String> lore(ItemStack stack) {
        List<String> lines = new ArrayList<>();
        ItemLore lore = stack.get(DataComponents.LORE);
        if (lore != null) {
            for (Component line : lore.lines()) lines.add(line.getString());
        }
        return lines;
    }

    private static String signature(AbstractContainerMenu menu) {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < ITEM_SLOTS; i++) {
            ItemStack stack = menu.slots.get(i).getItem();
            if (!stack.isEmpty()) out.append(i).append(stack.getHoverName().getString()).append(lore(stack));
        }
        return out.toString();
    }

    private void read(AbstractContainerMenu menu) {
        for (int i = 0; i < ITEM_SLOTS; i++) {
            ItemStack stack = menu.slots.get(i).getItem();
            if (stack.isEmpty()) continue;
            String name = stack.getHoverName().getString();
            // Different kinds share these names, so comparing them would be misleading.
            if (name.equals("Enchanted Book") || name.endsWith("Potion")) continue;
            List<String> lines = lore(stack);
            if (orders) Prices.bestOrder(lines).ifPresent(p -> sell.merge(name, p, Math::max));
            else Prices.cheapest(lines).ifPresent(p -> buy.merge(name, p, Math::min));
        }
    }

    static void say(Minecraft mc, String text) {
        if (mc.player != null) mc.player.sendSystemMessage(Component.literal("[Flip] " + text));
    }
}
