package app.vetroff.client.standalone;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

final class ProfileStore {
    record Profile(String id, String name, String link) {}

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
                profiles.add(new Profile(item.getString("id"), item.getString("name"), item.getString("link")));
            }
            return profiles;
        } catch (JSONException e) {
            return Collections.emptyList();
        }
    }

    Profile get(String id) {
        for (Profile profile : list()) {
            if (profile.id().equals(id)) return profile;
        }
        return null;
    }

    String selection() {
        return preferences.getString("selected", "");
    }

    void select(String id) {
        preferences.edit().putString("selected", id).apply();
    }

    void save(String id, String name, String link) throws JSONException {
        List<Profile> profiles = list();
        if (id == null) id = UUID.randomUUID().toString();
        Profile updated = new Profile(id, name, link);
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

    private void write(List<Profile> profiles, String selected) throws JSONException {
        JSONArray saved = new JSONArray();
        for (Profile profile : profiles) {
            saved.put(new JSONObject().put("id", profile.id()).put("name", profile.name()).put("link", profile.link()));
        }
        preferences.edit().putString("items", saved.toString()).putString("selected", selected).apply();
    }

    static boolean accepts(String link) {
        String scheme = "vetroff://";
        return link.startsWith(scheme) && link.length() > scheme.length()
            && link.length() <= 65536 && link.codePoints().noneMatch(Character::isWhitespace);
    }
}
