package pl.potki;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.fabricmc.loader.api.FabricLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

public class Config {
    public static class Potion {
        public boolean buy = false;
        public long buyMax = 0, sellMin = 0, sellAlone = 0;
    }
    public static class Entry {
        public String time, type, name;
        public long price;
    }

    // komendy i wzorce: sprawdź na serwerze i popraw w config/potkibot.json
    public String marketCommand = "rynek";
    public String sellCommand = "rynek wystaw {price}";
    public String priceRegex = "(?i)(?:cena|koszt)[^0-9]*([0-9][0-9 .,]*(?:mld|k|m)?)";
    public String saleRegex = "(?i).*kupił.*od ciebie.*?za[^0-9]*([0-9][0-9 .,]*(?:mld|k|m)?).*";
    public int confirmSlot = -1;          // slot przycisku "potwierdź", -1 = brak
    public int scanSeconds = 30;
    public int nextPageSlot = -1;         // -1 = szukaj przycisku po nazwie
    public String nextPageRegex = "(?i).*(następn|nastepn|dalej|next|»|→|->).*";
    public int maxPages = 200;
    public String form = "splash_potion"; // potion / splash_potion / lingering_potion
    public boolean brew = true;
    public Map<String, Potion> potions = new LinkedHashMap<>();
    public List<Entry> history = new ArrayList<>();
    public long earned, spent;
    public int bought, sold;

    public static Config I = new Config();
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static Path file() { return FabricLoader.getInstance().getConfigDir().resolve("potkibot.json"); }

    public static void load() {
        try {
            if (Files.exists(file())) I = GSON.fromJson(Files.readString(file()), Config.class);
        } catch (Exception e) {
            e.printStackTrace();
            try { Files.copy(file(), file().resolveSibling("potkibot.bak"),
                    java.nio.file.StandardCopyOption.REPLACE_EXISTING); } catch (Exception ignored) {}
        }
    }

    public static void save() {
        try { Files.writeString(file(), GSON.toJson(I)); } catch (Exception e) { e.printStackTrace(); }
    }

    public Potion potion(String id) { return potions.computeIfAbsent(id, k -> new Potion()); }

    public void record(boolean sale, String name, long price) {
        Entry e = new Entry();
        e.time = java.time.LocalDateTime.now().format(java.time.format.DateTimeFormatter.ofPattern("dd.MM HH:mm"));
        e.type = sale ? "SPRZEDAŻ" : "KUPNO";
        e.name = name;
        e.price = price;
        history.add(0, e);
        if (history.size() > 500) history.remove(history.size() - 1);
        if (sale) { earned += price; sold++; } else { spent += price; bought++; }
        save();
    }
}
