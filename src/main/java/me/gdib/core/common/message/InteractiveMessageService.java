package me.gdib.core.common.message;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;

import org.bukkit.ChatColor;
import org.bukkit.entity.Player;

import net.md_5.bungee.api.chat.BaseComponent;
import net.md_5.bungee.api.chat.ClickEvent;
import net.md_5.bungee.api.chat.HoverEvent;
import net.md_5.bungee.api.chat.TextComponent;

/** Builds legacy-coloured chat components without using server-internal NMS serializers. */
public final class InteractiveMessageService {

    private InteractiveMessageService() {
    }

    public static void sendChat(Player recipient, String header, String message, String hoverText,
            String suggestedCommand) {
        Objects.requireNonNull(recipient, "Recipient cannot be null");
        TextComponent root = new TextComponent("");
        append(root, header, hoverText, suggestedCommand, false);
        append(root, message, null, null, false);
        recipient.spigot().sendMessage(root);
    }

    /** Sends a legacy message where named tokens are replaced by clickable buttons. */
    public static void sendTemplate(Player recipient, String message, Map<String, Button> buttons) {
        Objects.requireNonNull(recipient, "Recipient cannot be null");
        Objects.requireNonNull(message, "Message cannot be null");
        Map<String, Button> safeButtons = buttons == null ? Collections.<String, Button>emptyMap() : buttons;
        TreeMap<Integer, Token> tokens = new TreeMap<>();
        for (Map.Entry<String, Button> entry : safeButtons.entrySet()) {
            String marker = "<" + entry.getKey() + ">";
            int from = 0;
            while (true) {
                int index = message.indexOf(marker, from);
                if (index < 0)
                    break;
                tokens.put(index, new Token(marker, entry.getValue()));
                from = index + marker.length();
            }
        }

        TextComponent root = new TextComponent("");
        int cursor = 0;
        for (Map.Entry<Integer, Token> entry : tokens.entrySet()) {
            int index = entry.getKey();
            if (index < cursor)
                continue;
            append(root, message.substring(cursor, index), null, null, false);
            Token token = entry.getValue();
            append(root, token.button.getText(), token.button.getHoverText(), token.button.getCommand(), true);
            cursor = index + token.marker.length();
        }
        append(root, message.substring(cursor), null, null, false);
        recipient.spigot().sendMessage(root);
    }

    private static void append(TextComponent root, String legacyText, String hoverText, String command,
            boolean clickable) {
        if (legacyText == null || legacyText.isEmpty())
            return;
        // Configuration values (for example clan button labels and hover lines) use
        // Bukkit's '&' legacy color syntax. Bungee's fromLegacyText only understands
        // section-sign formatting, so translate before creating components.
        String translatedText = ChatColor.translateAlternateColorCodes('&', legacyText);
        BaseComponent[] components = TextComponent.fromLegacyText(translatedText);
        for (BaseComponent component : components) {
            if (clickable || command != null) {
                if (command != null && !command.isEmpty()) {
                    ClickEvent.Action action = clickable ? ClickEvent.Action.RUN_COMMAND
                            : ClickEvent.Action.SUGGEST_COMMAND;
                    component.setClickEvent(new ClickEvent(action, command));
                }
                if (hoverText != null && !hoverText.isEmpty())
                    component.setHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT,
                            TextComponent.fromLegacyText(ChatColor.translateAlternateColorCodes('&', hoverText))));
            }
            root.addExtra(component);
        }
    }

    public static final class Button {
        private final String text;
        private final String hoverText;
        private final String command;

        public Button(String text, List<String> hoverLines, String command) {
            this.text = text == null ? "" : text;
            List<String> lines = hoverLines == null ? Collections.<String>emptyList() : hoverLines;
            this.hoverText = String.join("\n", lines);
            this.command = command;
        }

        public String getText() { return text; }
        public String getHoverText() { return hoverText; }
        public String getCommand() { return command; }
    }

    private static final class Token {
        private final String marker;
        private final Button button;
        private Token(String marker, Button button) {
            this.marker = marker;
            this.button = button;
        }
    }
}
