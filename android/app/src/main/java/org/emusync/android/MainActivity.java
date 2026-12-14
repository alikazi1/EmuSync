package org.emusync.android;

import android.app.*;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.widget.*;
import com.google.android.gms.auth.*;
import com.google.android.gms.auth.api.signin.*;
import com.google.android.gms.common.api.Scope;
import java.io.*;
import java.time.Instant;
import java.util.UUID;
import org.json.*;

public class MainActivity extends Activity {
  static final Scope DRIVE = new Scope("https://www.googleapis.com/auth/drive.file");
  static final Scope FULL = new Scope("https://www.googleapis.com/auth/drive");

  boolean steamLibrary() {
    return account != null && GoogleSignIn.hasPermissions(account, FULL);
  }

  void requestLibrary() {
    new AlertDialog.Builder(this)
        .setTitle("Connect SteamOS library")
        .setMessage(
            "To read and update saves created by another Google project, Google requires permission"
                + " to view, edit and delete all Drive files. EmuSync will look for your"
                + " EmuSync_Data folder. Choose the same account you use on SteamOS.")
        .setNegativeButton("Cancel", null)
        .setPositiveButton(
            "Continue",
            (dialog, which) -> {
              GoogleSignInOptions options =
                  new GoogleSignInOptions.Builder(GoogleSignInOptions.DEFAULT_SIGN_IN)
                      .requestEmail()
                      .requestScopes(DRIVE, FULL)
                      .build();
              startActivityForResult(GoogleSignIn.getClient(this, options).getSignInIntent(), 4);
            })
        .show();
  }

  GoogleSignInClient client;
  GoogleSignInAccount account;
  Uri folder;
  TextView status, path;
  LinearLayout layout;
  Spinner games;
  JSONArray records = new JSONArray();
  EditText name;
  String source;
  boolean busy;

  Button button(String label, Runnable action) {
    Button b = new Button(this);
    b.setText(label);
    layout.addView(b);
    b.setOnClickListener(
        v -> {
          if (!busy) action.run();
        });
    return b;
  }

  static String id() {
    return UUID.randomUUID().toString().replace("-", "");
  }

  @Override
  public void onCreate(Bundle state) {
    super.onCreate(state);
    client =
        GoogleSignIn.getClient(
            this,
            new GoogleSignInOptions.Builder(GoogleSignInOptions.DEFAULT_SIGN_IN)
                .requestEmail()
                .requestScopes(DRIVE)
                .build());
    source = getPreferences(0).getString("source", id());
    getPreferences(0).edit().putString("source", source).apply();
    String saved = getPreferences(0).getString("folder", null);
    if (saved != null) folder = Uri.parse(saved);
    account = GoogleSignIn.getLastSignedInAccount(this);
    if (account != null && !steamLibrary() && !GoogleSignIn.hasPermissions(account, DRIVE))
      account = null;
    show();
  }

  void show() {
    ScrollView scroll = new ScrollView(this);
    layout = new LinearLayout(this);
    layout.setOrientation(1);
    layout.setPadding(40, 96, 40, 64);
    scroll.addView(layout);
    setContentView(scroll);
    TextView title = new TextView(this);
    title.setTextSize(24);
    title.setText("EmuSync");

    android.graphics.drawable.Drawable logo = getDrawable(R.drawable.emusync);
    int size = (int) (44 * getResources().getDisplayMetrics().density);
    logo.setBounds(0, 0, size, size);
    title.setCompoundDrawables(logo, null, null, null);
    title.setCompoundDrawablePadding(size / 4);
    layout.addView(title);
    status = new TextView(this);
    layout.addView(status);
    if (!steamLibrary()) button("Connect SteamOS library", this::requestLibrary);
    if (account == null)
      button("Connect Google Drive", () -> startActivityForResult(client.getSignInIntent(), 3));
    else {
      button(
          "Sign out • " + account.getEmail(),
          () -> {
            busy = true;
            client
                .signOut()
                .addOnCompleteListener(
                    t -> {
                      busy = false;
                      account = null;
                      records = new JSONArray();
                      show();
                    });
          });
      button("Refresh Drive games", this::refresh);
      games = new Spinner(this);
      layout.addView(games);
      name = new EditText(this);
      name.setHint("Title for a new game");
      if (!steamLibrary()) layout.addView(name);
    }
    button(
        "Select game save folder",
        () -> startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).addFlags(67), 1));
    path = new TextView(this);
    path.setText(folder == null ? "No folder selected" : Uri.decode(folder.getLastPathSegment()));
    layout.addView(path);
    if (account != null) {
      button("Upload saves", () -> confirm(true));
      button("Download saves", () -> confirm(false));
      refresh();
    }
    button(
        "Export ZIP backup",
        () -> {
          if (ready())
            startActivityForResult(
                new Intent(Intent.ACTION_CREATE_DOCUMENT)
                    .setType("application/zip")
                    .addCategory(Intent.CATEGORY_OPENABLE)
                    .putExtra(Intent.EXTRA_TITLE, "game-backup.zip"),
                2);
        });
  }

  boolean ready() {
    if (folder != null) return true;
    status.setText("Select a save folder first.");
    return false;
  }

  @Override
  protected void onActivityResult(int request, int result, Intent data) {
    super.onActivityResult(request, result, data);
    try {
      if (request == 3 || request == 4) {
        GoogleSignInAccount signed =
            GoogleSignIn.getSignedInAccountFromIntent(data)
                .getResult(com.google.android.gms.common.api.ApiException.class);
        if (request == 4 && !GoogleSignIn.hasPermissions(signed, FULL))
          throw new IOException("Allow full Drive access to find SteamOS saves.");
        if (!GoogleSignIn.hasPermissions(signed, DRIVE)
            && !GoogleSignIn.hasPermissions(signed, FULL)) {
          throw new IOException("Drive permission required");
        }
        account = signed;
        show();
        return;
      }
      if (result != RESULT_OK || data == null || data.getData() == null) return;
      Uri uri = data.getData();
      if (request == 1) {
        getContentResolver().takePersistableUriPermission(uri, data.getFlags() & 3);
        folder = uri;
        getPreferences(0).edit().putString("folder", folder.toString()).apply();
        path.setText(Uri.decode(folder.getLastPathSegment()));
      }
      if (request == 2)
        run(
            false,
            d -> {
              new Saves(this, folder).export(getContentResolver().openOutputStream(uri, "wt"));
              return "Backup exported.";
            });
    } catch (Exception e) {
      status.setText("Could not complete request: " + e.getMessage());
    }
  }

  interface Work {
    String execute(Drive drive) throws Exception;
  }

  void run(boolean cloud, Work work) {
    busy = true;
    status.setText("Working…");
    new Thread(
            () -> {
              String message;
              try {
                Drive drive = null;
                if (cloud) {
                  String token =
                      GoogleAuthUtil.getToken(
                          this,
                          account.getAccount(),
                          "oauth2:" + (steamLibrary() ? FULL : DRIVE).getScopeUri());
                  drive = new Drive(token, steamLibrary());
                  drive.connect(false);
                }
                message = work.execute(drive);
              } catch (Exception e) {
                message = "Failed: " + e.getMessage();
              }
              String result = message;
              runOnUiThread(
                  () -> {
                    busy = false;
                    status.setText(result);
                  });
            })
        .start();
  }

  String load(Drive drive) throws Exception {
    JSONArray list = drive.new Item("game-list.json").list("games").getJSONArray("games");
    String[] labels = new String[list.length() + (drive.existingOnly ? 0 : 1)];
    if (!drive.existingOnly) labels[list.length()] = "Add new game";
    for (int i = 0; i < list.length(); i++) labels[i] = list.getJSONObject(i).getString("b");
    runOnUiThread(
        () -> {
          records = list;
          games.setAdapter(
              new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, labels));
        });
    if (list.length() == 0 && !drive.existingOnly)
      return "No games visible. For existing saves, tap Connect SteamOS library.";
    return list.length() + (drive.existingOnly ? " games in SteamOS library" : " games in Drive");
  }

  void refresh() {
    run(true, this::load);
  }

  void confirm(boolean upload) {
    if (!ready()) return;
    int index = games.getSelectedItemPosition();
    if (index < 0) {
      status.setText("Refresh Drive first.");
      return;
    }
    JSONObject selected = records.optJSONObject(index);
    String title = selected == null ? name.getText().toString().trim() : selected.optString("b");
    if (selected == null && (!upload || title.isEmpty())) {
      status.setText("Choose an existing game or enter a title to upload.");
      return;
    }
    new AlertDialog.Builder(this)
        .setTitle((upload ? "Upload " : "Download ") + title + "?")
        .setMessage(
            Uri.decode(folder.getLastPathSegment())
                + "\n"
                + (upload
                    ? "Replace the Drive save with this folder."
                    : "Overwrite matching local files. Other files will remain. Export a backup"
                        + " first.")
                + "\nLast sync: "
                + (selected == null ? "Never" : selected.optString("lst")))
        .setNegativeButton("Cancel", null)
        .setPositiveButton(
            "Continue", (d, w) -> run(true, drive -> sync(drive, selected, title, upload)))
        .show();
  }

  String sync(Drive drive, JSONObject selected, String title, boolean upload) throws Exception {
    drive.connect(upload && selected == null);
    Drive.Item catalog = drive.new Item("game-list.json");
    JSONObject data = catalog.list("games");
    JSONArray list = data.getJSONArray("games");
    JSONObject game = null;
    if (selected == null) {
      game = new JSONObject().put("id", id()).put("b", title).put("as", false);
      list.put(game);
    } else {
      for (int i = 0; i < list.length(); i++) {
        JSONObject candidate = list.getJSONObject(i);
        if (candidate.getString("id").equals(selected.getString("id"))) game = candidate;
      }
      if (game == null || !game.toString().equals(selected.toString()))
        throw new IOException("Game changed. Refresh first.");
    }
    String key = game.getString("id");
    if (!key.matches("[a-zA-Z0-9_-]+")) throw new IOException("Invalid game ID");
    Drive.Item zip = drive.new Item("game-" + key + ".zip");
    if (drive.existingOnly && zip.id == null)
      throw new IOException("Original save ZIP missing. Check SteamOS sync.");
    Saves saves = new Saves(this, folder);
    File temp = File.createTempFile("save", ".zip", getCacheDir());
    try {
      if (!upload) {
        try (OutputStream out = new FileOutputStream(temp)) {
          zip.read(out);
        }
        saves.restore(temp, game.getLong("sb"));
        return "Downloaded " + title;
      }
      saves.export(new FileOutputStream(temp));
      if (saves.bytes == 0) throw new IOException("No save data to upload");
      register(drive);
      try (InputStream in = new FileInputStream(temp)) {
        zip.write(in, temp.length(), "application/zip");
      }
      JSONObject locations = game.optJSONObject("sl");
      if (locations == null) locations = new JSONObject();
      game.put("sl", locations.put(source, folder.toString()))
          .put("lsf", source)
          .put("lst", Instant.now().truncatedTo(java.time.temporal.ChronoUnit.MILLIS).toString())
          .put(
              "lwt",
              Instant.ofEpochMilli(saves.latest == 0 ? System.currentTimeMillis() : saves.latest)
                  .toString())
          .put("sb", saves.bytes);
      catalog.write(data);
      load(drive);
      return "Uploaded " + title;
    } finally {
      temp.delete();
    }
  }

  void register(Drive drive) throws Exception {
    Drive.Item devices = drive.new Item("sync-sources.json");
    JSONObject data = devices.list("sources");
    JSONArray list = data.getJSONArray("sources");
    for (int i = 0; i < list.length(); i++)
      if (source.equals(list.getJSONObject(i).getString("id"))) return;
    list.put(
        new JSONObject()
            .put("id", source)
            .put("name", "Android")
            .put("storageProvider", 1)
            .put("osPlatform", 0));
    devices.write(data);
  }
}
