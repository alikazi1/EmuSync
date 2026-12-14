package org.emusync.android;

import java.io.*;
import java.security.MessageDigest;
import java.util.*;
import java.util.zip.*;

final class SaveComparison {
  enum Result {
    SAME("Already in sync"),
    LOCAL("Android changed • upload recommended"),
    CLOUD("Drive changed • download recommended"),
    BOTH("Conflict: both saves changed. Choose which to keep."),
    FIRST("First comparison: different saves. Check your progress before choosing.");
    final String message;

    Result(String message) {
      this.message = message;
    }
  }

  static Result compare(String local, String cloud, String base) {
    if (local.equals(cloud)) return Result.SAME;
    if (local.isEmpty()) return Result.CLOUD;
    if (cloud.isEmpty()) return Result.LOCAL;
    if (base == null) return Result.FIRST;
    if (base.equals(local)) return Result.CLOUD;
    if (base.equals(cloud)) return Result.LOCAL;
    return Result.BOTH;
  }

  // Ignore ZIP compression, entry order, OS separators and extraction timestamps.
  static String fingerprint(File file, long expected) throws Exception {
    TreeMap<String, byte[]> files = new TreeMap<>();
    MessageDigest digest = MessageDigest.getInstance("SHA-256");
    long total = 0;
    byte[] buffer = new byte[65536];
    try (ZipFile zip = new ZipFile(file)) {
      Enumeration<? extends ZipEntry> entries = zip.entries();
      while (entries.hasMoreElements()) {
        ZipEntry e = entries.nextElement();
        String path = String.join("/", Saves.parts(e.getName()));
        CRC32 crc = new CRC32();
        try (InputStream in = zip.getInputStream(e)) {
          for (int n; (n = in.read(buffer)) != -1; ) {
            total = Math.addExact(total, n);
            if (total > expected) throw new IOException("Save exceeds catalog size");
            digest.update(buffer, 0, n);
            crc.update(buffer, 0, n);
          }
        }
        if (crc.getValue() != e.getCrc() || files.put(path, digest.digest()) != null)
          throw new IOException("Corrupt or duplicate save entry");
      }
    }
    if (total != expected)
      throw new IOException(
          "Save size differs from catalog. Refresh after SteamOS finishes syncing.");
    if (files.isEmpty()) return "";
    for (Map.Entry<String, byte[]> entry : files.entrySet()) {
      digest.update(entry.getKey().getBytes("UTF-8"));
      digest.update((byte) 0);
      digest.update(entry.getValue());
    }
    return Base64.getEncoder().encodeToString(digest.digest());
  }
}
