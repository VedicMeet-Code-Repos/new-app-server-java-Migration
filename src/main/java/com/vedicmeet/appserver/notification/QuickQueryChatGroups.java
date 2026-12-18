package com.vedicmeet.appserver.notification;

import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Node notification-open-routes {@code chatGroups}: per-instance, in-memory message groups behind the
 * {@code query_chat} threaded notification (at most 50 messages per query, same as Node).
 */
@Component
public class QuickQueryChatGroups {

    static final int MAX_MESSAGES = 50;
    private static final String DEFAULT_ICON = "https://dummyjson.com/image/100";

    private final Map<String, List<Map<String, Object>>> groups = new ConcurrentHashMap<>();

    /** Node normalizeChatMessage: empty text is dropped, name and icon default. */
    static Map<String, Object> normalize(String text, long timestamp, String personName, String personIcon) {
        if (text == null || text.isEmpty()) return null;
        Map<String, Object> person = new LinkedHashMap<>();
        person.put("name", personName == null || personName.isEmpty() ? "Unknown" : personName);
        person.put("icon", personIcon == null || personIcon.isEmpty() ? DEFAULT_ICON : personIcon);
        Map<String, Object> message = new LinkedHashMap<>();
        message.put("text", text);
        message.put("timestamp", timestamp);
        message.put("person", person);
        return message;
    }

    /** Replaces the group (Node {@code chatGroups[id] = chats.map(normalize).filter(Boolean)}). */
    public void replace(String queryId, List<Map<String, Object>> messages) {
        List<Map<String, Object>> kept = new ArrayList<>();
        for (Map<String, Object> message : messages) if (message != null) kept.add(message);
        groups.put(queryId, kept);
    }

    /** Node appendMessageToGroup. */
    public synchronized void append(String queryId, String text, long timestamp, String personName,
                                    String personIcon) {
        Map<String, Object> message = normalize(text, timestamp, personName, personIcon);
        if (message == null) return;
        List<Map<String, Object>> group = groups.computeIfAbsent(queryId, ignored -> new ArrayList<>());
        group.add(message);
        if (group.size() > MAX_MESSAGES) {
            List<Map<String, Object>> tail = new ArrayList<>(group.subList(group.size() - MAX_MESSAGES, group.size()));
            groups.put(queryId, tail);
        }
    }

    public List<Map<String, Object>> messages(String queryId) {
        List<Map<String, Object>> group = groups.get(queryId);
        return group == null ? List.of() : List.copyOf(group);
    }

    /** @return true when a group existed. */
    public boolean remove(String queryId) {
        return groups.remove(queryId) != null;
    }

    public static Map<String, Object> message(String text, long timestamp, String personName, String personIcon) {
        return normalize(text, timestamp, personName, personIcon);
    }
}
