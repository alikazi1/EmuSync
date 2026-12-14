package org.emusync.android;

import android.net.Uri;
import java.io.*;
import java.net.*;
import org.json.*;

final class Drive {
  private static final String API = "https://www.googleapis.com/";
  private final String token;
  private String parent;

  final boolean existingOnly;

  Drive(String token, boolean existingOnly) {
    this.existingOnly = existingOnly;
    this.token = token;
  }

  private static void check(HttpURLConnection c) throws IOException {
    int code = c.getResponseCode();
    if (code < 200 || code >= 300)
      throw new IOException(
          "Drive HTTP " + code + (code == 412 ? " — cloud changed, refresh first" : ""));
  }

  private HttpURLConnection open(String path) throws IOException {
    HttpURLConnection c = (HttpURLConnection) new URL(API + path).openConnection();
    c.setConnectTimeout(15000);
    c.setReadTimeout(60000);
    c.setRequestProperty("Authorization", "Bearer " + token);
    return c;
  }

  private JSONObject json(String path, JSONObject body) throws Exception {
    HttpURLConnection c = open("drive/v3/files" + path);
    try {
      if (body != null) {
        c.setDoOutput(true);
        c.setRequestProperty("Content-Type", "application/json");
        try (OutputStream out = c.getOutputStream()) {
          out.write(body.toString().getBytes("UTF-8"));
        }
      }
      check(c);
      try (InputStream in = c.getInputStream();
          ByteArrayOutputStream bytes = new ByteArrayOutputStream()) {
        copy(in, bytes);
        return new JSONObject(bytes.toString("UTF-8"));
      }
    } finally {
      c.disconnect();
    }
  }

  static long copy(InputStream in, OutputStream out) throws IOException {
    byte[] buf = new byte[65536];
    long total = 0;
    for (int n; (n = in.read(buf)) != -1; ) {
      out.write(buf, 0, n);
      total += n;
    }
    return total;
  }

  private String find(String name) throws Exception {
    String q =
        "trashed=false and 'me' in owners and name='"
            + name
            + "' and "
            + (parent == null
                ? "mimeType='application/vnd.google-apps.folder'"
                : "'" + parent + "' in parents");
    JSONObject result = json("?fields=nextPageToken,files(id)&q=" + Uri.encode(q), null);
    JSONArray files = result.getJSONArray("files");
    if (files.length() > 1 || result.has("nextPageToken"))
      throw new IOException("Ambiguous Drive name: " + name);
    return files.length() == 0 ? null : files.getJSONObject(0).getString("id");
  }

  void connect(boolean create) throws Exception {
    if (parent != null) return;
    parent = find("EmuSync_Data");
    if (parent == null && existingOnly)
      throw new IOException(
          "No EmuSync_Data folder owned by this account. Check your SteamOS account.");
    if (parent == null && create)
      parent =
          json(
                  "",
                  new JSONObject()
                      .put("name", "EmuSync_Data")
                      .put("mimeType", "application/vnd.google-apps.folder"))
              .getString("id");
  }

  class Item {
    final String name, id;
    String tag;

    Item(String name) throws Exception {
      this(name, false);
    }

    Item(String name, boolean firstUpload) throws Exception {
      this.name = name;
      id = parent == null ? null : find(name);
      if (existingOnly && id == null && !firstUpload)
        throw new IOException("Missing SteamOS file: " + name);
    }

    void read(OutputStream out) throws Exception {
      if (id == null) throw new IOException("Missing " + name);
      HttpURLConnection c = open("drive/v3/files/" + id + "?alt=media");
      try {
        check(c);
        tag = c.getHeaderField("ETag");
        try (InputStream in = c.getInputStream()) {
          copy(in, out);
        }
      } finally {
        c.disconnect();
      }
    }

    JSONObject list(String key) throws Exception {
      if (id == null) return new JSONObject().put(key, new JSONArray());
      ByteArrayOutputStream out = new ByteArrayOutputStream();
      read(out);
      JSONObject data = new JSONObject(out.toString("UTF-8"));
      data.getJSONArray(key);
      return data;
    }

    void write(JSONObject data) throws Exception {
      byte[] bytes = data.toString().getBytes("UTF-8");
      write(new ByteArrayInputStream(bytes), bytes.length, "application/json");
    }

    void write(InputStream in, long length, String mime) throws Exception {
      if (id == null && find(name) != null) throw new IOException("Refresh before writing " + name);
      HttpURLConnection c =
          open("upload/drive/v3/files" + (id == null ? "" : "/" + id) + "?uploadType=multipart");
      try {
        c.setDoOutput(true);
        if (id != null) c.setRequestMethod("PATCH");
        if (tag != null) c.setRequestProperty("If-Match", tag);
        JSONObject meta = new JSONObject().put("name", name);
        if (id == null) meta.put("parents", new JSONArray().put(parent));
        String boundary = java.util.UUID.randomUUID().toString();
        c.setRequestProperty("Content-Type", "multipart/related; boundary=" + boundary);
        byte[] head =
            ("--"
                    + boundary
                    + "\r\nContent-Type: application/json; charset=UTF-8\r\n\r\n"
                    + meta
                    + "\r\n--"
                    + boundary
                    + "\r\nContent-Type: "
                    + mime
                    + "\r\n\r\n")
                .getBytes("UTF-8");
        byte[] tail = ("\r\n--" + boundary + "--\r\n").getBytes("UTF-8");
        c.setFixedLengthStreamingMode(head.length + length + tail.length);
        try (OutputStream out = c.getOutputStream()) {
          out.write(head);
          copy(in, out);
          out.write(tail);
        }
        check(c);
      } finally {
        c.disconnect();
      }
    }
  }
}
