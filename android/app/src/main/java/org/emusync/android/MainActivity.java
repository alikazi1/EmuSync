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
  TextView status, path, availability;
  Button rename;
  JSONObject deviceNames = new JSONObject();
  boolean returning;

  @Override
  protected void onRestart() {
    super.onRestart();
    returning = true;
  }

  @Override
  protected void onResume() {
    super.onResume();
    if (returning && account != null && !busy) refresh();
    returning = false;
  }

  String revisionKey(String key, String uri) {
    return "revision:" + accountKey() + key + ":" + uri;
  }

  String notice(JSONObject row) {
    if (row == null) return "";
    String key = row.optString("id");
    String uri =
        getPreferences(0)
            .getString(
                mappingKey(key, getPreferences(0).getInt("format:folder:" + accountKey() + key, 0)),
                "");
    String previous = getPreferences(0).getString(revisionKey(key, uri), "");
    return GameLibrary.notice(row, previous);
  }

  void showAvailability() {
    JSONObject row = records.optJSONObject(games.getSelectedItemPosition());
    if (row == null) {
      availability.setText("");
      return;
    }
    String text = notice(row);
    if (!row.isNull("lst")) {
      String device = row.optString("lsf");
      text +=
          " • "
              + (source.equals(device)
                  ? deviceName() + " (this device)"
                  : deviceNames.optString(device, "Other device"));
      text += "\nSave modified: " + date(modified(row));
    }
    availability.setText(text);
  }

  LinearLayout layout;
  Spinner games;
  JSONArray records = new JSONArray();

  String source;
  boolean busy;
  Button format;
  int mode;
  static final String[] FORMATS = {"Standard folder", "TOTK Native", "Twin Snakes • memory card"};

  void chooseFormat() {
    if (selectedId().equals("new")) {
      status.setText("Select a game first.");
      return;
    }
    new AlertDialog.Builder(this)
        .setTitle("Save format for this game")
        .setItems(
            FORMATS,
            (dialog, index) -> {
              if (index == mode) return;
              mode = index;
              getPreferences(0).edit().putInt("format:" + folderKey(), mode).apply();
              selectFolder();
              status.setText("Select the folder for " + FORMATS[index] + ".");
            })
        .show();
  }

  String mappingKey(String key, int type) {
    return "folder:" + accountKey() + key + (type == 0 ? "" : ":mode" + type);
  }

  String modeHelp() {
    if (mode == 1)
      return "Close TOTK Native. Select the same parent as Saves → Save folder. Reopen the game"
          + " after download.";
    if (mode == 2)
      return "Save states are session-only on Android. Use a dedicated folder with one"
                 + " GGSEA4_A.raw, GGSPA4_A.raw or GGSJA4_A.raw. If Android blocks the game folder,"
                 + " copy the card via USB before upload and back after download.";
    return "";
  }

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
    if (state != null) {
      pendingTitle = state.getString("pendingTitle");
      pendingAccount = state.getString("pendingAccount");
      pendingGame = state.getString("pendingGame");
    }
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
      rename = button("Rename device • " + deviceName(), this::renameDevice);
      button("Refresh Drive games", this::refresh);
      games = new Spinner(this);
      layout.addView(games);
      availability = new TextView(this);
      layout.addView(availability);
      button("+ Add game", this::addGame);
      format = button("Save format", this::chooseFormat);
    }
    button("Select or change save folder", () -> pickFolder(null));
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
              boolean switched =
                  !selectedId().equals(getPreferences(0).getString("selected:" + accountKey(), ""));
              selectFolder();
              if (switched && !busy) refresh();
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
    returning = false;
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
      if (request == 1) chosenFolder(uri, data.getFlags());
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
              new Saves(this, folder, account == null ? 0 : mode)
                  .export(getContentResolver().openOutputStream(uri, "wt"));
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
    JSONObject names = new JSONObject();
    {
      JSONArray devices =
          drive.new Item("sync-sources.json").list("sources").getJSONArray("sources");
      for (int i = 0; i < devices.length(); i++) {
        JSONObject device = devices.getJSONObject(i);
        names.put(device.getString("id"), device.optString("name", "Other device"));
      }
    }
    String[] labels = new String[list.length()];
    for (int i = 0; i < list.length(); i++) {
      JSONObject row = list.getJSONObject(i);
      labels[i] = row.getString("b") + (notice(row).startsWith("New") ? " • New save" : "");
    }
    runOnUiThread(
        () -> {
          String last = getPreferences(0).getString("selected:" + accountKey(), "");
          deviceNames = names;
          if (names.has(source))
            getPreferences(0)
                .edit()
                .putString("device:" + accountKey(), names.optString(source))
                .apply();
          rename.setText("Rename device • " + deviceName());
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
    mode = getPreferences(0).getInt("format:" + folderKey(), 0);
    format.setText("Save format • " + FORMATS[mode]);
    showAvailability();
    String uri = getPreferences(0).getString(mappingKey(selectedId(), mode), null);
    folder = uri == null ? null : Uri.parse(uri);
    path.setText(
        folder == null
            ? "Select a save folder for this game"
            : Uri.decode(folder.getLastPathSegment()));
    if (mode != 0) path.append("\n" + modeHelp());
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
    if (selected == null) {
      status.setText("Add or select a game first.");
      return;
    }
    run(true, drive -> sync(drive, selected, selected.optString("b"), action, null));
  }

  String pendingTitle, pendingAccount, pendingGame;

  @Override
  protected void onSaveInstanceState(Bundle state) {
    super.onSaveInstanceState(state);
    state.putString("pendingTitle", pendingTitle);
    state.putString("pendingAccount", pendingAccount);
    state.putString("pendingGame", pendingGame);
  }

  void addGame() {
    EditText input = new EditText(this);
    input.setHint("Game title");
    input.setSingleLine();
    AlertDialog dialog =
        new AlertDialog.Builder(this)
            .setTitle("Add game")
            .setMessage(
                "Already on Drive? Select the existing game instead. New games are added to the"
                    + " shared list without uploading saves.")
            .setView(input)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Choose folder", null)
            .show();
    dialog
        .getButton(AlertDialog.BUTTON_POSITIVE)
        .setOnClickListener(
            v -> {
              try {
                String title = GameLibrary.title(records, input.getText().toString());
                dialog.dismiss();
                pickFolder(title);
              } catch (Exception e) {
                input.setError(e.getMessage());
              }
            });
  }

  void pickFolder(String title) {
    if (account != null && title == null && selectedId().equals("new")) {
      status.setText("Add or select a game first.");
      return;
    }
    pendingTitle = title;
    pendingAccount = accountKey();
    pendingGame = selectedId();
    startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).addFlags(67), 1);
  }

  void chosenFolder(Uri uri, int flags) throws Exception {
    if (!accountKey().equals(pendingAccount))
      throw new IOException("Account changed. Choose the folder again.");
    if ((flags & 3) != 3) throw new IOException("Choose a folder that allows reading and writing.");
    if (account != null) {
      for (int i = 0; i < records.length(); i++) {
        JSONObject row = records.getJSONObject(i);
        String key = row.getString("id");
        if (pendingTitle == null && key.equals(pendingGame)) continue;
        for (int type = 0; type < FORMATS.length; type++)
          if (uri.toString().equals(getPreferences(0).getString(mappingKey(key, type), null)))
            throw new IOException("That folder is already assigned to " + row.getString("b"));
      }
    }
    getContentResolver().takePersistableUriPermission(uri, 3);
    if (pendingTitle != null) {
      String title = pendingTitle;
      new AlertDialog.Builder(this)
          .setTitle("Add " + title + "?")
          .setMessage(
              "Save folder: "
                  + uri.getLastPathSegment()
                  + "\nNo files will be transferred until you sync.")
          .setNegativeButton("Cancel", null)
          .setPositiveButton(
              "Add game", (d, w) -> run(true, drive -> createGame(drive, title, uri)))
          .show();
      return;
    }
    if (account == null) {
      folder = uri;
      getPreferences(0).edit().putString("folder", uri.toString()).apply();
      path.setText(uri.getLastPathSegment());
    } else {
      getPreferences(0)
          .edit()
          .putString(
              mappingKey(
                  pendingGame,
                  getPreferences(0).getInt("format:folder:" + accountKey() + pendingGame, 0)),
              uri.toString())
          .apply();
      selectFolder();
    }
    status.setText("Folder saved.");
  }

  String createGame(Drive drive, String title, Uri uri) throws Exception {
    drive.connect(true);
    Drive.Item catalog = drive.new Item("game-list.json");
    JSONObject data = catalog.list("games");
    String key = id();
    GameLibrary.append(data.getJSONArray("games"), title, key, source, uri.toString());
    register(drive);
    catalog.write(data);
    getPreferences(0)
        .edit()
        .putString("folder:" + accountKey() + key, uri.toString())
        .putString("selected:" + accountKey(), key)
        .apply();
    load(drive);
    return "Added " + title + ". Tap Sync when your save is ready.";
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
                    + "\nThe destination will be backed up. Close the game before transferring.")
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

    Drive.Item catalog = drive.new Item("game-list.json");
    JSONObject data = catalog.list("games");
    JSONArray list = data.getJSONArray("games");
    JSONObject game = null;
    for (int i = 0; i < list.length(); i++) {
      JSONObject candidate = list.getJSONObject(i);
      if (candidate.getString("id").equals(selected.getString("id"))) game = candidate;
    }
    if (game == null || (approved != null && !game.toString().equals(selected.toString())))
      throw new IOException("Game changed. Refresh first.");
    String key = game.getString("id");
    if (!key.matches("[a-zA-Z0-9_-]+")) throw new IOException("Invalid game ID");
    Drive.Item zip = drive.new Item("game-" + key + ".zip", game.isNull("lst"));
    if (drive.existingOnly && zip.id == null && !game.isNull("lst"))
      throw new IOException("Original save ZIP missing. Check SteamOS sync.");
    Saves saves = new Saves(this, folder, account == null ? 0 : mode);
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
        if (mode == 2) Card.check(remote, saves.cardName);
        if (mode == 1) TotkManifest.fromZip(remote, game.getLong("sb"), modified(game));
        cloud = SaveComparison.fingerprint(remote, game.getLong("sb"));
        if (cloud.isEmpty()) throw new IOException("Empty cloud archive");
      } else if (!game.isNull("lst")) throw new IOException("Cloud ZIP missing. Refresh first.");
      String mapping = mappingKey(key, mode);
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
        if (local.isEmpty()) throw new IOException("No saves yet. Save in the game first.");
        getPreferences(0)
            .edit()
            .putString(baseKey, local)
            .putString(revisionKey(key, folder.toString()), game.optString("lst"))
            .apply();
        load(drive);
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
      if (approved == null && !automatic) {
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
        saves.restore(remote, game.getLong("sb"), driveTime);
        saves.export(new FileOutputStream(temp));
        if (!SaveComparison.fingerprint(temp, saves.bytes).equals(cloud))
          return "Downloaded files differ from Drive. Check for extra local files before"
              + " uploading.";
        getPreferences(0)
            .edit()
            .putString(baseKey, cloud)
            .putString(revisionKey(key, folder.toString()), game.optString("lst"))
            .apply();
        load(drive);
        return "Downloaded "
            + title
            + (mode == 1
                ? " • Open TOTK Native to import."
                : mode == 2 ? " • Copy the card back if using a transfer folder." : " • in sync");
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
          .putString(revisionKey(key, folder.toString()), game.optString("lst"))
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

  String deviceName() {
    return getPreferences(0).getString("device:" + accountKey(), "Android");
  }

  void renameDevice() {
    EditText input = new EditText(this);
    input.setSingleLine();
    input.setText(deviceName());
    input.selectAll();
    AlertDialog dialog =
        new AlertDialog.Builder(this)
            .setTitle("Name this device")
            .setMessage("This name appears in your shared EmuSync device list.")
            .setView(input)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Save", null)
            .show();
    dialog
        .getButton(AlertDialog.BUTTON_POSITIVE)
        .setOnClickListener(
            v -> {
              String value = input.getText().toString().trim();
              if (value.isEmpty() || value.length() > 64) {
                input.setError("Use 1–64 characters.");
                return;
              }
              dialog.dismiss();
              run(
                  true,
                  drive -> {
                    drive.connect(true);
                    register(drive, value);
                    getPreferences(0).edit().putString("device:" + accountKey(), value).apply();
                    runOnUiThread(
                        () -> {
                          rename.setText("Rename device • " + value);
                          showAvailability();
                        });
                    return "Device name saved.";
                  });
            });
  }

  void register(Drive drive) throws Exception {
    register(drive, null);
  }

  void register(Drive drive, String requested) throws Exception {
    Drive.Item devices = drive.new Item("sync-sources.json");
    JSONObject data = devices.list("sources");
    if (GameLibrary.register(data.getJSONArray("sources"), source, requested, deviceName()))
      devices.write(data);
  }
}
