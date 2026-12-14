package org.emusync.android;

import static org.junit.Assert.*;
import java.io.IOException;
import org.junit.Test;

public class SavesTest {
  @Test public void readsDesktopPaths() throws IOException {
    for (String path : new String[] {"slot/1.sav", "slot\\1.sav"}) {
      assertArrayEquals(new String[] {"slot", "1.sav"}, Saves.parts(path));
    }
  }

  @Test public void rejectsUnsafeEntries() {
    for (String path : new String[] {"../save", "x/../../save", "/save", "C:\\save", "x\\..\\save", "x//save", ".", ""}) {
      assertThrows(IOException.class, () -> Saves.parts(path));
    }
  }
}
