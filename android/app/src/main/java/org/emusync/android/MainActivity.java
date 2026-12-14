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
      folder = null;
      path.setText("Loading games…");
      games.setOnItemSelectedListener(
          new AdapterView.OnItemSelectedListener() {
            public void onItemSelected(
                AdapterView<?> parent, android.view.View view, int index, long row) {
              selectFolder();
            }

            public void onNothingSelected(AdapterView<?> parent) {
              folder = null;
            }
          });
      button("Sync", () -> begin(Action.SYNC));
      button("Check latest save", () -> begin(Action.CHECK));
      button("Upload saves", () -> begin(Action.UPLOAD));
      button("Download saves", () -> begin(Action.DOWNLOAD));
      button("Automatic backups", this::backups);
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
        getPreferences(0)
            .edit()
            .putString(account == null ? "folder" : folderKey(), folder.toString())
            .apply();
        path.setText(Uri.decode(folder.getLastPathSegment()));
      }
      if (request == 5 && exporting != null)
        run(
            false,
            d -> {
              try (InputStream in = new FileInputStream(exporting);
                  OutputStream out = getContentResolver().openOutputStream(uri, "wt")) {
                Drive.copy(in, out);
              }
              return "Backup exported.";
            });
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
    if (games != null) games.setEnabled(false);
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
                    if (games != null) games.setEnabled(true);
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
          String last = getPreferences(0).getString("selected:" + accountKey(), "");
          records = list;
          games.setAdapter(
              new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, labels));
          for (int i = 0; i < list.length(); i++)
            if (last.equals(list.optJSONObject(i).optString("id"))) games.setSelection(i);
          selectFolder();
        });
    if (list.length() == 0 && !drive.existingOnly)
      return "No games visible. For existing saves, tap Connect SteamOS library.";
    return list.length() + (drive.existingOnly ? " games in SteamOS library" : " games in Drive");
  }

  void refresh() {
    run(true, this::load);
  }

  String accountKey() {
    return account == null ? "offline" : account.getEmail() + ":";
  }

  String selectedId() {
    JSONObject row =
        account == null || games == null
            ? null
            : records.optJSONObject(games.getSelectedItemPosition());
    return row == null ? "new" : row.optString("id");
  }

  String folderKey() {
    return "folder:" + accountKey() + selectedId();
  }

  void selectFolder() {
    String uri = getPreferences(0).getString(folderKey(), null);
    folder = uri == null ? null : Uri.parse(uri);
    path.setText(
        folder == null
            ? "Select a save folder for this game"
            : Uri.decode(folder.getLastPathSegment()));
    getPreferences(0).edit().putString("selected:" + accountKey(), selectedId()).apply();
  }

  File backupDir() {
    return new File(getFilesDir(), "backups/" + accountKey().hashCode());
  }

  void backup(File archive, String key, String side) throws Exception {
    File dir = backupDir();
    if (!dir.isDirectory() && !dir.mkdirs())
      throw new IOException("Cannot create backup directory");
    File target = new File(dir, key + "-" + side + "-" + System.currentTimeMillis() + ".zip");
    java.nio.file.Files.copy(archive.toPath(), target.toPath());
  }

  File exporting;

  void backups() {
    String key = selectedId() + "-";
    File[] files =
        backupDir().listFiles(f -> f.getName().startsWith(key) && f.getName().endsWith(".zip"));
    if (files == null || files.length == 0) {
      status.setText("No automatic backups for this game.");
      return;
    }
    java.util.Arrays.sort(files, (a, b) -> Long.compare(b.lastModified(), a.lastModified()));
    String[] labels = new String[files.length];
    for (int i = 0; i < files.length; i++)
      labels[i] =
          files[i].getName().substring(key.length()).split("-")[0]
              + " • "
              + date(files[i].lastModified());
    new AlertDialog.Builder(this)
        .setTitle("Export automatic backup")
        .setItems(
            labels,
            (d, i) -> {
              exporting = files[i];
              startActivityForResult(
                  new Intent(Intent.ACTION_CREATE_DOCUMENT)
                      .setType("application/zip")
                      .putExtra(Intent.EXTRA_TITLE, exporting.getName()),
                  5);
            })
        .show();
  }

  static String date(long ms) {
    return ms <= 0
        ? "Unknown"
        : java.text.DateFormat.getDateTimeInstance().format(new java.util.Date(ms));
  }

  static long modified(JSONObject game) {
    try {
      return java.time.OffsetDateTime.parse(game.getString("lwt")).toInstant().toEpochMilli();
    } catch (Exception ignored) {
      return 0;
    }
  }

  enum Action {
    CHECK,
    SYNC,
    UPLOAD,
    DOWNLOAD
  }

  void begin(Action action) {
    if (!ready()) return;
    int index = games.getSelectedItemPosition();
    if (index < 0) {
      status.setText("Refresh Drive first.");
      return;
    }
    JSONObject selected = records.optJSONObject(index);
    String title = selected == null ? name.getText().toString().trim() : selected.optString("b");
    if (selected == null && (action != Action.UPLOAD || title.isEmpty())) {
      status.setText("Choose an existing game or enter a title and use Upload saves.");
      return;
    }
    if (selected == null) {
      new AlertDialog.Builder(this)
          .setTitle("Create " + title + "?")
          .setMessage(path.getText())
          .setNegativeButton("Cancel", null)
          .setPositiveButton(
              "Upload", (d, w) -> run(true, drive -> sync(drive, null, title, action, null)))
          .show();
    } else run(true, drive -> sync(drive, selected, title, action, null));
  }

  void choose(
      JSONObject game,
      String title,
      String summary,
      String revision,
      Action action,
      boolean local,
      boolean cloud) {
    if (isFinishing() || isDestroyed()) return;
    AlertDialog.Builder dialog =
        new AlertDialog.Builder(this)
            .setTitle(title)
            .setMessage(
                summary
                    + "\n"
                    + path.getText()
                    + "\nThe destination will be backed up. Download replaces matching files only.")
            .setNeutralButton("Cancel", null);
    if (local && action != Action.DOWNLOAD)
      dialog.setPositiveButton(
          "Upload to Drive",
          (d, w) -> run(true, drive -> sync(drive, game, title, Action.UPLOAD, revision)));
    if (cloud && action != Action.UPLOAD)
      dialog.setNegativeButton(
          "Download to phone",
          (d, w) -> run(true, drive -> sync(drive, game, title, Action.DOWNLOAD, revision)));
    dialog.show();
  }

  String sync(Drive drive, JSONObject selected, String title, Action action, String approved)
      throws Exception {
    drive.connect(selected == null);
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
      if (game == null || (approved != null && !game.toString().equals(selected.toString())))
        throw new IOException("Game changed. Refresh first.");
    }
    String key = game.getString("id");
    if (!key.matches("[a-zA-Z0-9_-]+")) throw new IOException("Invalid game ID");
    Drive.Item zip = drive.new Item("game-" + key + ".zip");
    if (drive.existingOnly && zip.id == null)
      throw new IOException("Original save ZIP missing. Check SteamOS sync.");
    Saves saves = new Saves(this, folder);
    File temp = File.createTempFile("save", ".zip", getCacheDir());
    File remote = File.createTempFile("drive", ".zip", getCacheDir());
    try {
      saves.export(new FileOutputStream(temp));
      String local = SaveComparison.fingerprint(temp, saves.bytes);
      String cloud = "";
      if (zip.id != null) {
        try (OutputStream out = new FileOutputStream(remote)) {
          zip.read(out);
        }
        cloud = SaveComparison.fingerprint(remote, game.getLong("sb"));
        if (cloud.isEmpty()) throw new IOException("Empty cloud archive");
      } else if (!game.isNull("lst")) throw new IOException("Cloud ZIP missing. Refresh first.");
      String mapping = "folder:" + accountKey() + key;
      String baseKey = "baseline:" + mapping + ":" + folder;
      String base = getPreferences(0).getString(baseKey, null);
      SaveComparison.Result result = SaveComparison.compare(local, cloud, base);
      long driveTime = modified(game);
      String summary =
          result.message
              + "\nAndroid: "
              + (local.isEmpty() ? "Empty" : date(saves.latest))
              + "\nDrive: "
              + (cloud.isEmpty() ? "Empty" : date(driveTime));
      if (result == SaveComparison.Result.SAME) {
        if (local.isEmpty()) throw new IOException("No saves found");
        getPreferences(0).edit().putString(baseKey, local).apply();
        return summary;
      }
      if (action == Action.UPLOAD && saves.bytes == 0)
        throw new IOException("No save data to upload");
      if (action == Action.DOWNLOAD && cloud.isEmpty())
        throw new IOException("Nothing to download");
      String revision = local + ":" + cloud + ":" + folder;
      if (approved != null && !approved.equals(revision))
        throw new IOException("Saves changed. Check again.");
      boolean automatic =
          action == Action.SYNC
              && (result == SaveComparison.Result.LOCAL || result == SaveComparison.Result.CLOUD);
      if (selected != null && approved == null && !automatic) {
        if (!local.isEmpty()
            && !cloud.isEmpty()
            && driveTime > 0
            && saves.latest > 0
            && driveTime != saves.latest)
          summary +=
              "\nLater timestamp: "
                  + (driveTime > saves.latest ? "Drive" : "Android")
                  + " (copying can change dates)";
        String info = summary;
        boolean downloadable = !cloud.isEmpty();
        JSONObject current = game;
        runOnUiThread(
            () -> choose(current, title, info, revision, action, saves.bytes > 0, downloadable));
        return summary;
      }
      boolean upload = automatic ? result == SaveComparison.Result.LOCAL : action == Action.UPLOAD;
      if (!upload) {
        if (!local.isEmpty()) backup(temp, key, "Android");
        saves.restore(remote, game.getLong("sb"));
        saves.export(new FileOutputStream(temp));
        if (!SaveComparison.fingerprint(temp, saves.bytes).equals(cloud))
          return "Downloaded files differ from Drive. Check for extra local files before"
                     + " uploading.";
        getPreferences(0).edit().putString(baseKey, cloud).apply();
        return "Downloaded " + title + " • in sync";
      }
      if (saves.bytes == 0) throw new IOException("No save data to upload");
      if (!cloud.isEmpty()) backup(remote, key, "Drive");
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
      getPreferences(0)
          .edit()
          .putString(baseKey, local)
          .putString(mapping, folder.toString())
          .putString("selected:" + accountKey(), key)
          .apply();
      load(drive);
      return "Uploaded " + title;
    } finally {
      temp.delete();
      remote.delete();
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
