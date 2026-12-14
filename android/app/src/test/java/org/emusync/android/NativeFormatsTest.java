package org.emusync.android;

import static org.junit.Assert.*;

import java.io.*;
import java.util.zip.*;
import org.junit.Test;

public class NativeFormatsTest {
  static File sample(String path) throws IOException {
    File f = File.createTempFile("game", ".zip");
    try (ZipOutputStream zip = new ZipOutputStream(new FileOutputStream(f))) {
      zip.putNextEntry(new ZipEntry(path));
      zip.write("abc".getBytes("UTF-8"));
    }
    return f;
  }

  @Test
  public void manifestRoundTrip() throws Exception {
    File f = sample("slot_00/progress.sav");
    try {
      TotkManifest m =
          TotkManifest.parse(new String(TotkManifest.fromZip(f, 3, 123).encode(), "UTF-8"));
      m.check(
          "slot_00/progress.sav",
          3,
          "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad");
      assertEquals(123, m.latest);
      assertThrows(IOException.class, () -> m.check("slot_00/progress.sav", 3, "changed"));
      assertEquals("sync-000011", TotkManifest.next(TotkManifest.generation("sync-000010")));
      assertEquals(-1, TotkManifest.generation("sync-001.partial"));
    } finally {
      f.delete();
    }
  }

  @Test
  public void wrongLayoutFails() throws Exception {
    File f = sample("user/slot_00/progress.sav");
    try {
      assertThrows(IOException.class, () -> TotkManifest.fromZip(f, 3, 123));
    } finally {
      f.delete();
    }
  }

  @Test
  public void cardOnlyAndSameRegion() throws Exception {
    File f = sample("GGSEA4_A.raw");
    try {
      assertEquals("GGSEA4_A.raw", Card.check(f, null));
      assertThrows(IOException.class, () -> Card.check(f, "GGSJA4_A.raw"));
      assertFalse(Card.matches("slot.state"));
    } finally {
      f.delete();
    }
  }
}
