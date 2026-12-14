package org.emusync.android;

import java.io.IOException;
import org.json.*;

final class GameLibrary {
  static boolean register(JSONArray list, String source, String requested, String fallback)
      throws Exception {
    for (int i = 0; i < list.length(); i++) {
      JSONObject row = list.getJSONObject(i);
      if (source.equals(row.getString("id"))) {
        if (requested == null || requested.equals(row.optString("name"))) return false;
        row.put("name", requested);
        return true;
      }
    }
    list.put(
        new JSONObject()
            .put("id", source)
            .put("name", requested == null ? fallback : requested)
            .put("storageProvider", 1)
            .put("osPlatform", 0));
    return true;
  }

  static String notice(JSONObject game, String previous) {
    if (game.isNull("lst")) return "No cloud save yet";
    if (previous.isEmpty()) return "Drive save available";
    if (previous.equals(game.optString("lst"))) return "No new Drive save";
    return "New Drive save • tap Sync to compare";
  }

  static String title(JSONArray games, String input) throws Exception {
    String text = input.trim();
    if (text.isEmpty()) throw new IOException("Enter a game title.");
    for (int i = 0; i < games.length(); i++) {
      if (games.getJSONObject(i).getString("b").trim().equalsIgnoreCase(text))
        throw new IOException("Game already listed. Select it and choose its save folder.");
    }
    return text;
  }

  static void append(JSONArray games, String input, String id, String source, String folder)
      throws Exception {
    String name = title(games, input);
    games.put(
        new JSONObject()
            .put("id", id)
            .put("b", name)
            .put("as", false)
            .put("sl", new JSONObject().put(source, folder))
            .put("sb", 0)
            .put("lst", JSONObject.NULL)
            .put("lsf", JSONObject.NULL)
            .put("lwt", JSONObject.NULL));
  }
}
