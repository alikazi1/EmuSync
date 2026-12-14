package org.emusync.android;

import java.io.*;
import java.security.*;
import java.time.Instant;
import java.util.*;
import java.util.zip.*;
import org.json.*;

final class TotkManifest {
  static final String TOP = "TotK Native saves",
      NAME = "totk-native-saves.json",
      TITLE = "0100F2C0115B6000";
  static final long MAX = 128L << 20;
  final Map<String, JSONObject> entries = new LinkedHashMap<>();
  long total, latest;
  boolean slot;

  static long generation(String name) {
    return name != null && name.matches("sync-[0-9]{1,18}")
        ? Long.parseLong(name.substring(5))
        : -1;
  }

  static String next(long highest) throws IOException {
    if (highest >= 999999999999999999L) throw new IOException("Invalid generation number");
    return String.format(Locale.ROOT, "sync-%06d", highest + 1);
  }

  static String hash(MessageDigest digest) {
    return String.format(Locale.ROOT, "%064x", new java.math.BigInteger(1, digest.digest()));
  }

  void add(JSONObject entry) throws Exception {
    String path = entry.getString("path");
    String[] parts = Saves.parts(path);
    long size = entry.getLong("size");
    long limit = path.matches("(?i).*\\.(sav|dat|jpg|jpeg|bin)") ? 32L << 20 : 1L << 20;
    if (path.contains("\\")
        || parts[0].equals(TOP)
        || parts[0].equals(NAME)
        || parts[0].equals(NAME + ".tmp")
        || entries.size() >= 16384
        || size < 0
        || size > limit
        || total + size > MAX
        || !entry.getString("sha256").matches("[a-f0-9]{64}")
        || entries.containsKey(path)) throw new IOException("Invalid TOTK save entry: " + path);
    for (String part : parts)
      if (part.startsWith(".") && part.endsWith(".partial"))
        throw new IOException("Unfinished save");
    entries.put(path, entry);
    total += size;
    latest = Math.max(latest, entry.optLong("mtime", 0));
    if (path.matches("slot_[0-9]{2}/progress\\.sav") && size > 0) slot = true;
  }

  void validate() throws IOException {
    if (!slot)
      throw new IOException(
          "Expected slot_00/progress.sav or another TOTK slot directly inside the save folder.");
  }

  static TotkManifest parse(String json) throws Exception {
    JSONObject object = new JSONObject(json);
    if (object.getInt("format") != 1 || !TITLE.equalsIgnoreCase(object.getString("title_id")))
      throw new IOException("Wrong TOTK save format");
    TotkManifest m = new TotkManifest();
    JSONArray files = object.getJSONArray("files");
    for (int i = 0; i < files.length(); i++) m.add(files.getJSONObject(i));
    m.validate();
    return m;
  }

  static TotkManifest fromZip(File archive, long expected, long modified) throws Exception {
    if (expected <= 0 || expected > MAX) throw new IOException("Invalid TOTK save size");
    TotkManifest m = new TotkManifest();
    try (ZipFile zip = new ZipFile(archive)) {
      Enumeration<? extends ZipEntry> entries = zip.entries();
      while (entries.hasMoreElements()) {
        ZipEntry entry = entries.nextElement();
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        try (InputStream in = zip.getInputStream(entry)) {
          byte[] buf = new byte[65536];
          long count = 0;
          for (int n; (n = in.read(buf)) != -1; ) {
            count += n;
            if (m.total + count > expected) throw new IOException("Oversized save");
            digest.update(buf, 0, n);
          }
          if (count != entry.getSize()) throw new IOException("Truncated save");
        }
        m.add(
            new JSONObject()
                .put("path", entry.getName().replace('\\', '/'))
                .put("size", entry.getSize())
                .put("sha256", hash(digest))
                .put("mtime", modified > 0 ? modified : System.currentTimeMillis()));
      }
    }
    m.validate();
    if (m.total != expected) throw new IOException("Wrong save size");
    return m;
  }

  byte[] encode() throws Exception {
    validate();
    return new JSONObject()
        .put("format", 1)
        .put("title_id", TITLE)
        .put(
            "exported_at",
            Instant.now().truncatedTo(java.time.temporal.ChronoUnit.SECONDS).toString())
        .put("device", "EmuSync")
        .put("app_version", "0.6")
        .put("files", new JSONArray(entries.values()))
        .toString()
        .getBytes("UTF-8");
  }

  void check(String path, long size, String digest) throws Exception {
    JSONObject entry = entries.get(path);
    if (entry == null || entry.getLong("size") != size || !entry.getString("sha256").equals(digest))
      throw new IOException(
          "TOTK save changed or incomplete: " + path + ". Close the game and retry.");
  }
}
