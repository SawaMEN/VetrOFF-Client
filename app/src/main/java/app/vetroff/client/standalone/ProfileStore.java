package app.vetroff.client.standalone;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

final class ProfileStore {
    record Profile(String id, String name, Protocol protocol, String link, String subscription) {}
    record Subscription(String id, String name, String url) {}

    private final SharedPreferences preferences;

    ProfileStore(Context context) {
        preferences = context.getSharedPreferences("profiles", Context.MODE_PRIVATE);
    }

    List<Profile> list() {
        try {
            JSONArray saved = new JSONArray(preferences.getString("items", "[]"));
            List<Profile> profiles = new ArrayList<>();
            for (int i = 0; i < saved.length(); i++) {
                JSONObject item = saved.getJSONObject(i);
                profiles.add(new Profile(item.getString("id"), item.getString("name"),
                    Protocol.stored(item.optString("protocol", "VETROFF")), item.getString("link"),
                    item.optString("subscription")));
            }
            return profiles;
        } catch (JSONException e) {
            return new ArrayList<>();
        }
    }

    Profile get(String id) {
        for (Profile profile : list()) {
            if (profile.id().equals(id)) return profile;
        }
        return null;
    }

    Set<String> bypassPackages() {
        return new HashSet<>(preferences.getStringSet("bypassApps", java.util.Collections.emptySet()));
    }

    void setBypassPackages(Set<String> packages) {
        preferences.edit().putStringSet("bypassApps", new HashSet<>(packages)).apply();
    }

    String selection() {
        return preferences.getString("selected", "");
    }

    void select(String id) {
        preferences.edit().putString("selected", id).apply();
    }

    void save(String id, String name, Protocol protocol, String link) throws JSONException {
        List<Profile> profiles = list();
        if (id == null) id = UUID.randomUUID().toString();
        Profile updated = new Profile(id, name, protocol, link, "");
        boolean replaced = false;
        for (int i = 0; i < profiles.size(); i++) {
            if (profiles.get(i).id().equals(id)) {
                profiles.set(i, updated);
                replaced = true;
                break;
            }
        }
        if (!replaced) profiles.add(updated);
        write(profiles, id);
    }

    void delete(String id) throws JSONException {
        List<Profile> profiles = list();
        profiles.removeIf(profile -> profile.id().equals(id));
        String active = selection();
        if (id.equals(active)) active = profiles.isEmpty() ? "" : profiles.get(0).id();
        write(profiles, active);
    }

    List<Subscription> subscriptions() {
        List<Subscription> items = new ArrayList<>();
        try {
            JSONArray saved = new JSONArray(preferences.getString("subscriptions", "[]"));
            for (int i = 0; i < saved.length(); i++) {
                JSONObject item = saved.getJSONObject(i);
                items.add(new Subscription(item.getString("id"), item.getString("name"), item.getString("url")));
            }
        } catch (JSONException e) {
            return new ArrayList<>();
        }
        return items;
    }

    void importEntries(List<SubscriptionImport.Entry> entries) throws JSONException {
        List<Profile> existing = list();
        for (SubscriptionImport.Entry entry : entries) {
            boolean exists = existing.stream().anyMatch(profile -> profile.link().equals(entry.link()));
            if (!exists) existing.add(new Profile(UUID.randomUUID().toString(), entry.name(),
                entry.protocol(), entry.link(), ""));
        }
        String selected = selection();
        if (selected.isEmpty() && !existing.isEmpty()) selected = existing.get(0).id();
        write(existing, selected);
    }

    void updateSubscription(Subscription subscription, List<SubscriptionImport.Entry> entries) throws JSONException {
        List<Subscription> sources = subscriptions();
        sources.removeIf(source -> source.id().equals(subscription.id()));
        sources.add(subscription);
        List<Profile> next = new ArrayList<>();
        Map<String, Profile> previous = new LinkedHashMap<>();
        for (Profile profile : list()) {
            if (subscription.id().equals(profile.subscription())) previous.put(profile.link(), profile);
            else next.add(profile);
        }
        for (SubscriptionImport.Entry entry : entries) {
            Profile profile = previous.get(entry.link());
            String id = profile == null ? UUID.randomUUID().toString() : profile.id();
            next.add(new Profile(id, entry.name(), entry.protocol(), entry.link(), subscription.id()));
        }
        String selected = selectionOrFirst(next);
        preferences.edit().putString("items", encode(next).toString())
            .putString("selected", selected).putString("subscriptions", encodeSubscriptions(sources).toString()).apply();
    }

    void deleteSubscription(String id) throws JSONException {
        List<Subscription> sources = subscriptions();
        sources.removeIf(source -> source.id().equals(id));
        List<Profile> next = list();
        next.removeIf(profile -> id.equals(profile.subscription()));
        preferences.edit().putString("items", encode(next).toString())
            .putString("selected", selectionOrFirst(next))
            .putString("subscriptions", encodeSubscriptions(sources).toString()).apply();
    }

    private String selectionOrFirst(List<Profile> items) {
        String active = selection();
        for (Profile item : items) {
            if (item.id().equals(active)) return active;
        }
        return items.isEmpty() ? "" : items.get(0).id();
    }

    private void write(List<Profile> profiles, String selected) throws JSONException {
        preferences.edit().putString("items", encode(profiles).toString()).putString("selected", selected).apply();
    }

    private static JSONArray encode(List<Profile> profiles) throws JSONException {
        JSONArray saved = new JSONArray();
        for (Profile profile : profiles) {
            saved.put(new JSONObject().put("id", profile.id()).put("name", profile.name())
                .put("protocol", profile.protocol().name()).put("link", profile.link())
                .put("subscription", profile.subscription()));
        }
        return saved;
    }

    private static JSONArray encodeSubscriptions(List<Subscription> sources) throws JSONException {
        JSONArray saved = new JSONArray();
        for (Subscription source : sources) {
            saved.put(new JSONObject().put("id", source.id()).put("name", source.name()).put("url", source.url()));
        }
        return saved;
    }
}
