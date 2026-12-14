package org.emusync.android;

import java.io.*;
import java.util.zip.*;

final class Card {
  static boolean matches(String path) {
    return path.matches("GGS[EPJ]A4_A[.]raw");
  }

  static String check(File archive, String local) throws IOException {
    try (ZipFile zip = new ZipFile(archive)) {
      if (zip.size() != 1)
        throw new IOException(
            "Use a dedicated save folder containing just the Twin Snakes memory card.");
      ZipEntry entry = zip.entries().nextElement();
      if (!matches(entry.getName()) || entry.getSize() <= 0)
        throw new IOException("Expected a Twin Snakes region A-slot .raw file");
      if (local != null && !local.equals(entry.getName()))
        throw new IOException("Different Twin Snakes regions. Check the selected card.");
      return entry.getName();
    }
  }
}
