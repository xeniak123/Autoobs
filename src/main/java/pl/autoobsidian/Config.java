package pl.autoobsidian;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.fabricmc.loader.api.FabricLoader;

import java.nio.file.Files;
import java.nio.file.Path;

/** Ustawienia i statystyki zapisywane do config/autoobsidian.json. */
public final class Config {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    public static Config I = new Config();

    // --- główne ---
    public String homeCommand = "home";
    public int bedSlot = 20;            // slot łóżka w GUI "Twoje domki" (0-based)
    public int postTpWaitMs = 1000;     // czekanie po teleporcie
    public int netherWaitMs = 1000;     // czekanie w Netherze po wejściu
    public int tpTimeoutS = 20;         // limit czekania na teleport po /home
    public int portalRadius = 24;
    public int minHealth = 8;
    public double smooth = 0.25;        // płynność głowy 0.1–0.6
    public int maxPauseMs = 300;        // maks. losowa przerwa między blokami
    public int pickSlot = 5;            // slot kilofa na pasku (1–9)
    public int maxRetries = 3;
    public boolean sprint = true;
    public boolean spawnSet = false;
    public int spawnX, spawnY, spawnZ;

    // --- rynek ---
    public boolean listEnabled = false;
    public String price = "480";
    public int maxListings = 3;         // limit serwera: maks. 3 przedmioty na rynku
    public int activeListings = 0;      // ile naszych stosów (wg bota) jest teraz na rynku

    // --- serwer ---
    public boolean autoJoin = false;
    public String password = "";
    public String serverAddress = "anarchia.gg";
    public int rejoinDelayS = 8;
    public int compassSlot = 5;         // slot paska 1–9
    public int heartSlot = 2;           // zapasowy slot serca w GUI (0-based)
    public int lobbyWalkMs = 2200;

    // --- przetrwanie ---
    public boolean repairEnabled = true;
    public int repairPercent = 25;
    public boolean eatEnabled = true;
    public int eatBelow = 14;
    public int eatTo = 19;
    public boolean fleeEnabled = true;

    // --- statystyki łączne ---
    public long totalMined = 0;
    public long totalCycles = 0;
    public long totalListed = 0;

    private static Path path() {
        return FabricLoader.getInstance().getConfigDir().resolve("autoobsidian.json");
    }

    public static void load() {
        try {
            Path p = path();
            if (Files.exists(p)) {
                Config c = GSON.fromJson(Files.readString(p), Config.class);
                if (c != null) I = c;
            }
        } catch (Exception e) {
            System.err.println("[AutoObsidian] Nie można wczytać configu: " + e);
        }
        I.sanitize();
    }

    public static void save() {
        try {
            I.sanitize();
            Files.writeString(path(), GSON.toJson(I));
        } catch (Exception e) {
            System.err.println("[AutoObsidian] Nie można zapisać configu: " + e);
        }
    }

    /** Pilnuje, żeby wartości z pliku/GUI były w sensownych granicach. */
    public void sanitize() {
        if (homeCommand == null || homeCommand.isBlank()) homeCommand = "home";
        if (price == null || !price.matches("\\d{1,9}")) price = "480";
        if (password == null) password = "";
        if (serverAddress == null || serverAddress.isBlank()) serverAddress = "anarchia.gg";
        smooth = Math.max(0.1, Math.min(0.6, smooth));
        pickSlot = Math.max(1, Math.min(9, pickSlot));
        compassSlot = Math.max(1, Math.min(9, compassSlot));
        maxListings = Math.max(1, Math.min(3, maxListings));
        maxRetries = Math.max(0, Math.min(20, maxRetries));
        bedSlot = Math.max(0, Math.min(53, bedSlot));
        heartSlot = Math.max(0, Math.min(53, heartSlot));
        portalRadius = Math.max(4, Math.min(64, portalRadius));
        minHealth = Math.max(1, Math.min(19, minHealth));
        maxPauseMs = Math.max(0, Math.min(5000, maxPauseMs));
        activeListings = Math.max(0, Math.min(maxListings, activeListings));
    }
}
