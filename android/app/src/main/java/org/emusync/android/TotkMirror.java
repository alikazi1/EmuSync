package org.emusync.android;

import android.content.ContentResolver;
import androidx.documentfile.provider.DocumentFile;
import java.io.*;
import java.security.*;
import java.util.*;
import java.util.zip.*;

final class TotkMirror {
  final ContentResolver resolver;
  final DocumentFile root;
  long highest;
  long latest;
  long bytes;

  TotkMirror(ContentResolver resolver, DocumentFile root) {
    this.resolver = resolver;
    this.root = root;
  }

  DocumentFile top() throws IOException {
    String name = root.getName();
    if (!root.isDirectory() || !root.canRead() || TotkManifest.generation(name) >= 0)
      throw new IOException("Select the same parent folder as TOTK Native → Saves → Save folder.");
    return TotkManifest.TOP.equals(name) ? root : root.findFile(TotkManifest.TOP);
  }

  TreeMap<Long, DocumentFile> generations(DocumentFile top) throws IOException {
    TreeMap<Long, DocumentFile> dirs = new TreeMap<>();
    if (top != null) {
      if (!top.isDirectory() || !top.canRead()) throw new IOException("Cannot read TOTK folder");
      for (DocumentFile dir : top.listFiles()) {
        long n = TotkManifest.generation(dir.getName());
        if (n >= 0 && dirs.put(n, dir) != null) throw new IOException("Duplicate TOTK generation");
      }
    }
    return dirs;
  }

  TotkManifest read(DocumentFile file) throws Exception {
    try (InputStream in = resolver.openInputStream(file.getUri());
        ByteArrayOutputStream out = new ByteArrayOutputStream()) {
      byte[] buf = new byte[16384];
      for (int n; (n = in.read(buf)) != -1; ) {
        if (out.size() + n > 28 * 1024 * 1024) throw new IOException("Oversized TOTK manifest");
        out.write(buf, 0, n);
      }
      return TotkManifest.parse(out.toString("UTF-8"));
    }
  }

  void export(ZipOutputStream out) throws Exception {
    TreeMap<Long, DocumentFile> dirs = generations(top());
    highest = dirs.isEmpty() ? 0 : dirs.lastKey();
    bytes = latest = 0;
    for (DocumentFile generation : dirs.descendingMap().values()) {
      DocumentFile manifest = generation.findFile(TotkManifest.NAME);
      if (manifest == null) continue;
      TotkManifest m = read(manifest);
      verify(generation, m, out);
      latest = m.latest;
      bytes = m.total;
      return;
    }
    if (!dirs.isEmpty())
      throw new IOException("TOTK copy incomplete. Close the game and wait for its folder sync.");
  }

  void verify(DocumentFile dir, TotkManifest m, ZipOutputStream zip) throws Exception {
    Map<String, DocumentFile> files = new HashMap<>();
    index(dir, "", files);
    if (!files.keySet().equals(m.entries.keySet()))
      throw new IOException("TOTK files differ from manifest. Wait for the game to finish saving.");
    byte[] buffer = new byte[65536];
    for (String path : m.entries.keySet()) {
      MessageDigest digest = MessageDigest.getInstance("SHA-256");
      if (zip != null) zip.putNextEntry(new ZipEntry(path));
      long count = 0;
      try (InputStream in = resolver.openInputStream(files.get(path).getUri())) {
        for (int n; (n = in.read(buffer)) != -1; ) {
          count += n;
          if (count > m.entries.get(path).getLong("size"))
            throw new IOException("TOTK file changed");
          digest.update(buffer, 0, n);
          if (zip != null) zip.write(buffer, 0, n);
        }
      }
      m.check(path, count, TotkManifest.hash(digest));
      if (zip != null) zip.closeEntry();
    }
  }

  void index(DocumentFile dir, String prefix, Map<String, DocumentFile> files) throws IOException {
    for (DocumentFile child : dir.listFiles()) {
      String name = child.getName();
      if (name == null || Saves.parts(name).length != 1)
        throw new IOException("Unsafe TOTK filename");
      String path = prefix + name;
      if (path.equals(TotkManifest.NAME) || name.startsWith(".") && name.endsWith(".partial"))
        continue;
      if (child.isDirectory()) index(child, path + "/", files);
      else if (files.put(path, child) != null) throw new IOException("Duplicate TOTK file");
    }
  }

  void restore(ZipFile zip, TotkManifest manifest) throws Exception {
    DocumentFile parent = top();
    if (parent == null) parent = root.createDirectory(TotkManifest.TOP);
    if (parent == null || !TotkManifest.TOP.equals(parent.getName()))
      throw new IOException("Cannot create TOTK mirror");
    TreeMap<Long, DocumentFile> dirs = generations(parent);
    if ((dirs.isEmpty() ? 0 : dirs.lastKey()) != highest)
      throw new IOException("TOTK changed. Check again.");
    String name = TotkManifest.next(highest);
    DocumentFile next = parent.createDirectory(name);
    if (next == null || !name.equals(next.getName()))
      throw new IOException("Cannot create " + name);
    // Only publish the manifest after a complete read-back. Older generations stay intact.
    Saves.extract(zip, next, resolver, true);
    verify(next, manifest, null);
    if (generations(parent).lastKey() != highest + 1)
      throw new IOException("Another save appeared. Check again.");
    byte[] data = manifest.encode();
    DocumentFile marker = next.createFile("application/octet-stream", TotkManifest.NAME);
    if (marker == null || !TotkManifest.NAME.equals(marker.getName()))
      throw new IOException("Cannot publish TOTK save");
    try (OutputStream out = resolver.openOutputStream(marker.getUri(), "wt")) {
      out.write(data);
    }
  }
}
