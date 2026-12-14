package org.emusync.android;

import static org.junit.Assert.*;

import java.io.IOException;
import org.json.*;
import org.junit.Test;

public class GameLibraryTest {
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
