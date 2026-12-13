package pl.autoobsidian;

import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.minecraft.text.Text;

import java.util.ArrayDeque;
import java.util.Deque;

/** Zapamiętuje ostatnie wiadomości z czatu (do odczytu odpowiedzi serwera po /wystaw). */
public final class ChatLog {
    public record Msg(long time, String text) {}

    private static final Deque<Msg> LOG = new ArrayDeque<>();

    public static void register() {
        ClientReceiveMessageEvents.GAME.register((Text message, boolean overlay) -> {
            if (!overlay) add(message.getString());
        });
        ClientReceiveMessageEvents.CHAT.register((message, signed, sender, params, ts) -> add(message.getString()));
    }

    private static synchronized void add(String s) {
        if (s == null || s.isBlank()) return;
        LOG.addLast(new Msg(System.currentTimeMillis(), s));
        while (LOG.size() > 40) LOG.removeFirst();
        try {
            Bot.I.onChat(s);
        } catch (Throwable ignored) {
        }
    }

    /** Ostatnia wiadomość od podanego czasu (lub null). */
    public static synchronized String lastSince(long since) {
        String r = null;
        for (Msg m : LOG) if (m.time() >= since) r = m.text();
        return r;
    }
}
