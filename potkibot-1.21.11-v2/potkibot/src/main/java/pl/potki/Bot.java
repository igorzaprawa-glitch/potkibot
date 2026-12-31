package pl.potki;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.ingame.BrewingStandScreen;
import net.minecraft.client.gui.screen.ingame.HandledScreen;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.LoreComponent;
import net.minecraft.component.type.PotionContentsComponent;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.potion.Potion;
import net.minecraft.potion.Potions;
import net.minecraft.registry.Registries;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.screen.BrewingStandScreenHandler;
import net.minecraft.screen.slot.Slot;
import net.minecraft.screen.slot.SlotActionType;
import net.minecraft.text.Text;
import java.util.*;
import java.util.regex.*;

public class Bot {
    enum State { IDLE, SCAN, CONFIRM, VERIFY, SELL, SEND, REOPEN }
    public static boolean running = false;
    public static String status = "Wyłączony";
    private static State state = State.IDLE;
    private static int wait = 0, timeout = 0;
    private static final Map<String, Long> cheapest = new HashMap<>();
    private static String buyId;
    private static long buyPrice, sellPrice;
    private static int countBefore;
    private static int pageNo, dealPage, pageTries;
    private static boolean buying;
    private static String lastPage = "";

    public static void toggle() {
        running = !running;
        state = State.IDLE;
        wait = 20;
        status = running ? "Działa" : "Wyłączony";
    }

    static String id(ItemStack s) {
        PotionContentsComponent c = s.get(DataComponentTypes.POTION_CONTENTS);
        return c == null || c.potion().isEmpty() ? null : c.potion().get().getIdAsString();
    }

    public static String name(RegistryEntry<Potion> p) {
        String id = p.getIdAsString();
        String n = PotionContentsComponent.createStack(Items.POTION, p).getName().getString();
        return n + (id.contains(":long_") ? " (długa)" : id.contains(":strong_") ? " (II)" : "");
    }

    private static Item form() {
        return switch (Config.I.form) {
            case "potion" -> Items.POTION;
            case "lingering_potion" -> Items.LINGERING_POTION;
            default -> Items.SPLASH_POTION;
        };
    }

    static long money(String s) {
        s = s.toLowerCase().replace(" ", "");
        long mult = 1;
        if (s.endsWith("mld")) { mult = 1_000_000_000L; s = s.substring(0, s.length() - 3); }
        else if (s.endsWith("k")) { mult = 1_000; s = s.substring(0, s.length() - 1); }
        else if (s.endsWith("m")) { mult = 1_000_000; s = s.substring(0, s.length() - 1); }
        s = s.replaceAll("[.,](?=\\d{3}(\\D|$))", "").replace(',', '.').replaceAll("\\.$", "");
        try { return Math.round(Double.parseDouble(s) * mult); } catch (Exception e) { return -1; }
    }

    static void onChat(String msg) {
        if (!running) return;
        Matcher m = Pattern.compile(Config.I.saleRegex).matcher(msg);
        if (m.matches()) Config.I.record(true, "potka", money(m.group(1)));
    }

    private static int count(MinecraftClient mc, String id) {
        int n = 0;
        for (int i = 0; i < 36; i++) {
            ItemStack s = mc.player.getInventory().getStack(i);
            if (s.isOf(form()) && id.equals(id(s))) n += s.getCount();
        }
        return n;
    }

    static void tick(MinecraftClient mc) {
        if (!running || mc.player == null || mc.interactionManager == null) return;
        if (wait > 0) { wait--; return; }
        wait = 8;
        if (mc.currentScreen instanceof BrewingStandScreen bs) {
            if (Config.I.brew) brew(mc, bs.getScreenHandler());
            return;
        }
        switch (state) {
            case IDLE -> {
                if (mc.currentScreen != null) return;
                cheapest.clear();
                dealPage = -1;
                buying = false;
                openMarket(mc);
            }
            case SCAN -> {
                if (mc.currentScreen instanceof HandledScreen<?> hs) scan(mc, hs);
                else if (--timeout <= 0) { status = "Rynek się nie otworzył"; state = State.IDLE; wait = 200; }
            }
            case CONFIRM -> {
                if (mc.currentScreen instanceof HandledScreen<?> hs) {
                    int c = Config.I.confirmSlot;
                    if (c >= 0 && c < hs.getScreenHandler().slots.size())
                        mc.interactionManager.clickSlot(hs.getScreenHandler().syncId, c, 0, SlotActionType.PICKUP, mc.player);
                }
                state = State.VERIFY;
                wait = 30;
            }
            case VERIFY -> {
                if (mc.currentScreen != null) mc.player.closeHandledScreen();
                if (count(mc, buyId) > countBefore) Config.I.record(false, buyId, buyPrice);
                state = State.SELL;
            }
            case SELL -> sell(mc);
            case REOPEN -> openMarket(mc);
            case SEND -> {
                mc.player.networkHandler.sendChatCommand(
                        Config.I.sellCommand.replace("{price}", Long.toString(sellPrice)));
                status = "Wystawiono za " + sellPrice + "$";
                state = State.IDLE;
                wait = Config.I.scanSeconds * 20;
            }
        }
    }

    private static void openMarket(MinecraftClient mc) {
        mc.player.networkHandler.sendChatCommand(Config.I.marketCommand);
        pageNo = 0;
        lastPage = "";
        pageTries = 4;
        timeout = 10;
        state = State.SCAN;
        wait = 25;
    }

    private static void click(MinecraftClient mc, HandledScreen<?> hs, Slot slot) {
        mc.interactionManager.clickSlot(hs.getScreenHandler().syncId, slot.id, 0, SlotActionType.PICKUP, mc.player);
    }

    private static List<Slot> market(MinecraftClient mc, HandledScreen<?> hs) {
        return hs.getScreenHandler().slots.stream().filter(s -> s.inventory != mc.player.getInventory()).toList();
    }

    // cena całej oferty albo -1 (brak ceny, zła forma, własna oferta)
    private static long offerPrice(MinecraftClient mc, ItemStack s) {
        LoreComponent lore = s.get(DataComponentTypes.LORE);
        if (id(s) == null || !s.isOf(form()) || lore == null) return -1;
        Pattern price = Pattern.compile(Config.I.priceRegex);
        String me = mc.player.getName().getString();
        long p = -1;
        for (Text line : lore.lines()) {
            String t = line.getString();
            if (t.contains(me)) return -1;
            Matcher m = price.matcher(t);
            if (m.find()) p = money(m.group(1));
        }
        return p > 0 ? p : -1;
    }

    private static Slot nextButton(List<Slot> slots) {
        int fixed = Config.I.nextPageSlot;
        if (fixed >= 0) return fixed < slots.size() && slots.get(fixed).hasStack() ? slots.get(fixed) : null;
        Pattern next = Pattern.compile(Config.I.nextPageRegex);
        for (Slot s : slots)
            if (s.hasStack() && id(s.getStack()) == null && next.matcher(s.getStack().getName().getString()).matches())
                return s;
        return null;
    }

    private static void scan(MinecraftClient mc, HandledScreen<?> hs) {
        List<Slot> slots = market(mc, hs);
        StringBuilder sig = new StringBuilder();
        for (Slot s : slots) {
            ItemStack st = s.getStack();
            sig.append(st.getCount()).append(st.getName().getString());
            LoreComponent l = st.get(DataComponentTypes.LORE);
            if (l != null) l.lines().forEach(t -> sig.append(t.getString()));
            sig.append(';');
        }
        // strona jeszcze się nie zmieniła
        if (sig.toString().equals(lastPage)) {
            if (--pageTries <= 0) finishScan(mc);
            return;
        }
        lastPage = sig.toString();
        for (Slot slot : slots) {
            ItemStack s = slot.getStack();
            long p = offerPrice(mc, s);
            if (p < 0) continue;
            String id = id(s);
            long unit = p / s.getCount();
            if (buying) {
                if (pageNo == dealPage && id.equals(buyId) && p == buyPrice) {
                    countBefore = count(mc, buyId);
                    click(mc, hs, slot);
                    state = State.CONFIRM;
                    wait = 20;
                    return;
                }
                continue;
            }
            cheapest.merge(id, unit, Math::min);
            Config.Potion cfg = Config.I.potion(id);
            // zapamiętujemy najtańszą okazję ze wszystkich stron
            if (cfg.buy && unit <= cfg.buyMax && mc.player.getInventory().getEmptySlot() >= 0
                    && (dealPage < 0 || p < buyPrice)) {
                dealPage = pageNo;
                buyId = id;
                buyPrice = p;
            }
        }
        status = "Skanuję stronę " + (pageNo + 1);
        Slot next = nextButton(slots);
        if (next == null || pageNo + 1 >= Config.I.maxPages || (buying && pageNo >= dealPage)) {
            finishScan(mc);
            return;
        }
        click(mc, hs, next);
        pageNo++;
        pageTries = 4;
        wait = 12;
    }

    private static void finishScan(MinecraftClient mc) {
        status = "Przeskanowano stron: " + (pageNo + 1);
        mc.player.closeHandledScreen();
        if (!buying && dealPage >= 0) {
            buying = true;   // otwórz rynek jeszcze raz i idź do okazji
            state = State.REOPEN;
            wait = 20;
        } else {
            state = State.SELL;
        }
    }

    private static void sell(MinecraftClient mc) {
        var inv = mc.player.getInventory();
        String strength = Potions.LONG_STRENGTH.getIdAsString();
        for (int i = 0; i < 36; i++) {
            ItemStack s = inv.getStack(i);
            String id = id(s);
            if (id == null || !s.isOf(form())) continue;
            Config.Potion cfg = Config.I.potion(id);
            if (!id.equals(strength) && !cfg.buy) continue;
            // bez ustawionej ceny minimalnej nie wystawiamy
            if (cfg.sellMin <= 0) continue;
            Long low = cheapest.get(id);
            long price = low != null ? low - 1 : cfg.sellAlone;
            if (price < cfg.sellMin) continue;
            int hot = i;
            if (i >= 9) {
                hot = inv.getSelectedSlot();
                mc.interactionManager.clickSlot(mc.player.playerScreenHandler.syncId, i, hot, SlotActionType.SWAP, mc.player);
            }
            inv.setSelectedSlot(hot);
            sellPrice = price;
            state = State.SEND;
            wait = 10;
            return;
        }
        state = State.IDLE;
        wait = Config.I.scanSeconds * 20;
    }

    // otwórz alchemię ręcznie, bot sam przekłada składniki
    private static void brew(MinecraftClient mc, BrewingStandScreenHandler h) {
        if (!h.getCursorStack().isEmpty()) return;
        if (h.getBrewTime() > 0) { status = "Warzenie..."; return; }
        if (h.getFuel() == 0 && h.getSlot(4).getStack().isEmpty()) { put(mc, h, Items.BLAZE_POWDER, 4); return; }
        if (!h.getSlot(3).getStack().isEmpty()) return;
        ItemStack b = ItemStack.EMPTY;
        for (int i = 0; i < 3 && b.isEmpty(); i++) b = h.getSlot(i).getStack();
        if (b.isEmpty()) {
            for (int i = 5; i < h.slots.size(); i++) {
                ItemStack s = h.getSlot(i).getStack();
                if (s.isOf(Items.POTION) && Potions.WATER.getIdAsString().equals(id(s))) { move(mc, h, i); return; }
            }
            status = "Brak butelek z wodą";
            return;
        }
        String id = id(b);
        if (Potions.WATER.getIdAsString().equals(id)) put(mc, h, Items.NETHER_WART, 3);
        else if (Potions.AWKWARD.getIdAsString().equals(id)) put(mc, h, Items.BLAZE_POWDER, 3);
        else if (Potions.STRENGTH.getIdAsString().equals(id)) put(mc, h, Items.REDSTONE, 3);
        else if (b.isOf(Items.POTION) && form() != Items.POTION) put(mc, h, Items.GUNPOWDER, 3);
        else if (b.isOf(Items.SPLASH_POTION) && form() == Items.LINGERING_POTION) put(mc, h, Items.DRAGON_BREATH, 3);
        else for (int i = 0; i < 3; i++) if (h.getSlot(i).hasStack()) { move(mc, h, i); return; }
    }

    private static void move(MinecraftClient mc, BrewingStandScreenHandler h, int slot) {
        mc.interactionManager.clickSlot(h.syncId, slot, 0, SlotActionType.QUICK_MOVE, mc.player);
    }

    private static void put(MinecraftClient mc, BrewingStandScreenHandler h, Item item, int target) {
        for (int i = 5; i < h.slots.size(); i++) {
            if (!h.getSlot(i).getStack().isOf(item)) continue;
            mc.interactionManager.clickSlot(h.syncId, i, 0, SlotActionType.PICKUP, mc.player);
            mc.interactionManager.clickSlot(h.syncId, target, 1, SlotActionType.PICKUP, mc.player);
            mc.interactionManager.clickSlot(h.syncId, i, 0, SlotActionType.PICKUP, mc.player);
            return;
        }
        status = "Brakuje: " + item.getName().getString();
    }
}
