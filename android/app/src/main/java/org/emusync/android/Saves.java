package org.emusync.android;

import android.content.*;
import android.net.Uri;
import androidx.documentfile.provider.DocumentFile;
import java.io.*;
import java.util.*;
import java.util.zip.*;

final class Saves {
  final ContentResolver resolver;
  final DocumentFile root;
  long bytes, latest;

  final TotkMirror mirror;
  final boolean card;
  String cardName;

  Saves(Context context, Uri tree, int mode) {
    resolver = context.getContentResolver();
    root = DocumentFile.fromTreeUri(context, tree);
    mirror = mode == 1 ? new TotkMirror(resolver, root) : null;
    card = mode == 2;
  }

  static String[] parts(String path) throws IOException {
    String[] parts = path.replace('\\', '/').split("/", -1);
    for (String p : parts)
      if (p.isEmpty() || p.equals(".") || p.equals("..") || p.contains(":") || p.indexOf(0) >= 0)
        throw new IOException("Unsafe save path");
    return parts;
  }

  void export(OutputStream out) throws Exception {
    bytes = latest = 0;
    try (ZipOutputStream zip = new ZipOutputStream(out)) {
      if (mirror != null) {
        mirror.export(zip);
        bytes = mirror.bytes;
        latest = mirror.latest;
        return;
      }
      cardName = null;
      if (TotkManifest.TOP.equals(root.getName()) || TotkManifest.generation(root.getName()) >= 0)
        throw new IOException("Select TOTK Native mode and its parent folder.");
      latest = root.lastModified();
      walk(root, "", zip);
    }
  }

  private void walk(DocumentFile dir, String prefix, ZipOutputStream zip) throws IOException {
    android.database.Cursor cursor =
        resolver.query(
            android.provider.DocumentsContract.buildChildDocumentsUriUsingTree(
                root.getUri(), android.provider.DocumentsContract.getDocumentId(dir.getUri())),
            new String[] {"document_id"},
            null,
            null,
            null);
    if (cursor == null) throw new IOException("Cannot list saves");
    DocumentFile[] children;
    try (android.database.Cursor listing = cursor) {
      children = dir.listFiles();
      if (children.length != cursor.getCount()) throw new IOException("Incomplete folder listing");
    }
    for (DocumentFile f : children) {
      String name = f.getName();
      if (name == null || parts(name).length != 1) throw new IOException("Invalid file name");
      if (name.equals(TotkManifest.TOP) || name.equals(TotkManifest.NAME))
        throw new IOException("Choose TOTK Native mode before syncing this folder.");
      if (card) {
        if (!Card.matches(name) || cardName != null || f.isDirectory() || f.length() == 0)
          throw new IOException(
              "Use an empty folder or a folder with one Twin Snakes A-slot card only.");
        cardName = name;
      }
      latest = Math.max(latest, f.lastModified());
      if (f.isDirectory()) {
        walk(f, prefix + name + "/", zip);
        continue;
      }
      zip.putNextEntry(new ZipEntry(prefix + name));
      try (InputStream in = resolver.openInputStream(f.getUri())) {
        if (in == null) throw new IOException("Cannot open " + name);
        bytes += Drive.copy(in, zip);
      }
      zip.closeEntry();
    }
  }

  void restore(File archive, long expected, long modified) throws Exception {
    try (ZipFile zip = new ZipFile(archive)) {
      List<? extends ZipEntry> entries = Collections.list(zip.entries());
      long total = 0;
      Set<String> paths = new HashSet<>();
      for (ZipEntry entry : entries) {
        String path = String.join("/", parts(entry.getName()));
        if (!paths.add(path) || entry.getSize() < 0) throw new IOException("Invalid archive");
        total = Math.addExact(total, entry.getSize());
      }
      if (entries.isEmpty() || total != expected)
        throw new IOException("Archive differs from game metadata");
      if (mirror != null) mirror.restore(zip, TotkManifest.fromZip(archive, expected, modified));
      else extract(zip, root, resolver, false);
    }
  }

  static void extract(ZipFile zip, DocumentFile root, ContentResolver resolver, boolean fresh)
      throws IOException {
    Map<String, DocumentFile> folders = new HashMap<>();
    for (ZipEntry entry : Collections.list(zip.entries())) {
      String prefix = "";
      String[] names = parts(entry.getName());
      DocumentFile dir = root;
      for (int i = 0; i < names.length; i++) {
        boolean file = i == names.length - 1;
        prefix += "/" + names[i];
        DocumentFile child = fresh ? folders.get(prefix) : dir.findFile(names[i]);
        if (child == null)
          child =
              file
                  ? dir.createFile("application/octet-stream", names[i])
                  : dir.createDirectory(names[i]);
        if (child == null || !names[i].equals(child.getName()) || child.isDirectory() == file)
          throw new IOException("Cannot restore " + names[i]);
        if (!file) folders.put(prefix, child);
        dir = child;
      }
      try (InputStream in = zip.getInputStream(entry);
          OutputStream out = resolver.openOutputStream(dir.getUri(), "wt")) {
        if (out == null || Drive.copy(in, out) != entry.getSize())
          throw new IOException("Incomplete restore");
      }
    }
  }
}
