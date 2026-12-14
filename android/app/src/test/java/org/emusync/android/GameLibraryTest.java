package org.emusync.android;

import static org.junit.Assert.*;

import java.io.IOException;
import org.json.*;
import org.junit.Test;

public class GameLibraryTest {
  @Test
  public void renameKeepsDeviceIdAndOtherSources() throws Exception {
    JSONArray list = new JSONArray();
    GameLibrary.register(list, "deck", "Steam Deck", "");
    GameLibrary.register(list, "phone", null, "Android");
    assertTrue(GameLibrary.register(list, "phone", "Pixel", "Android"));
    assertFalse(GameLibrary.register(list, "phone", null, "Android"));
    assertEquals(2, list.length());
    assertEquals("Steam Deck", list.getJSONObject(0).getString("name"));
    assertEquals("phone", list.getJSONObject(1).getString("id"));
    assertEquals("Pixel", list.getJSONObject(1).getString("name"));
  }

  @Test
  public void detectsCloudUpdatesPerGame() throws Exception {
    JSONObject row = new JSONObject();
    assertEquals("No cloud save yet", GameLibrary.notice(row, ""));
    row.put("lst", "2026-12-14T05:00:00Z");
    assertEquals("Drive save available", GameLibrary.notice(row, ""));
    assertEquals("No new Drive save", GameLibrary.notice(row, row.getString("lst")));
    assertTrue(GameLibrary.notice(row, "2026-12-13T03:00:00Z").startsWith("New Drive save"));
  }

  @Test
  public void appendPreservesExistingGamesAndSeparateLocations() throws Exception {
    JSONArray games = new JSONArray();
    GameLibrary.append(games, " A ", "first", "phone", "tree/a");
    games.getJSONObject(0).getJSONObject("sl").put("deck", "/home/deck/a");
    String before = games.getJSONObject(0).toString();
    GameLibrary.append(games, "B", "second", "phone", "tree/b");
    assertEquals(2, games.length());
    assertEquals(before, games.getJSONObject(0).toString());
    JSONObject second = games.getJSONObject(1);
    assertEquals("second", second.getString("id"));
    assertEquals("tree/b", second.getJSONObject("sl").getString("phone"));
    assertTrue(second.isNull("lst"));
    assertEquals(0, second.getLong("sb"));
  }

  @Test
  public void duplicateOrBlankTitlesDoNotChangeList() throws Exception {
    JSONArray games = new JSONArray();
    GameLibrary.append(games, "TOTK", "first", "phone", "tree/a");
    for (String title : new String[] {" totk ", " "})
      assertThrows(
          IOException.class, () -> GameLibrary.append(games, title, "new", "phone", "tree/b"));
    assertEquals(1, games.length());
  }
}
