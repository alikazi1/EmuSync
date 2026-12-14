package org.emusync.android;

import static org.emusync.android.SaveComparison.*;
import static org.emusync.android.SaveComparison.Result.*;
import static org.junit.Assert.*;

import java.io.*;
import java.util.zip.*;
import org.junit.Test;

public class ComparisonTest {
  @Test
  public void directions() {
    assertEquals(SAME, compare("a", "a", null));
    assertEquals(FIRST, compare("a", "b", null));
    assertEquals(BOTH, compare("a", "b", "c"));
    assertEquals(LOCAL, compare("a", "b", "b"));
    assertEquals(CLOUD, compare("a", "b", "a"));
    assertEquals(CLOUD, compare("", "b", null));
    assertEquals(LOCAL, compare("a", "", null));
  }

  static String sample(String path, int value) throws Exception {
    File file = File.createTempFile("save", ".zip");
    try {
      try (ZipOutputStream out = new ZipOutputStream(new FileOutputStream(file))) {
        out.putNextEntry(new ZipEntry(path));
        out.write(value);
      }
      return fingerprint(file, 1);
    } finally {
      file.delete();
    }
  }

  @Test
  public void comparesContentAcrossPlatforms() throws Exception {
    assertEquals(sample("slot/a", 1), sample("slot\\a", 1));
    assertNotEquals(sample("slot/a", 1), sample("slot/a", 2));
  }
}
