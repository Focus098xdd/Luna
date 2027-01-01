package io.github.focus098xdd.luna.link;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.text.format.DateUtils;
import android.text.format.Formatter;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;

import com.example.luna.common.Peer;
import com.example.luna.feature.link.LinkResult;
import com.example.luna.feature.link.LunaConnect;
import com.example.luna.feature.link.RemoteFile;

import io.github.focus098xdd.luna.R;
import io.github.focus098xdd.luna.ui.AppWindow;
import io.github.focus098xdd.luna.ui.IosDialog;
import io.github.focus098xdd.luna.ui.LunaTheme;

import java.util.List;

/** The files of a linked device: open folders, copy a file here, or send one into the folder shown. */
@SuppressWarnings("deprecation") // a plain Activity has no other way to get a result
public final class FilesActivity extends Activity {
    private static final int REQUEST_FILE = 1;
    private static final String STATE_FOLDER = "folder";

    private Peer peer;
    private LinkUi ui;
    private String folder = "";

    @Override protected void attachBaseContext(Context base) {
        super.attachBaseContext(base);
        applyOverrideConfiguration(LunaTheme.override(base));
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        peer = LinkActivity.find(getIntent().getStringExtra(RemoteActivity.EXTRA_PEER));
        if (peer == null) {
            finish();
            return;
        }
        if (state != null) folder = state.getString(STATE_FOLDER, "");
        ui = new LinkUi(this);
        AppWindow.onBack(this, this::back);
        open(folder);
    }

    @Override protected void onSaveInstanceState(@NonNull Bundle state) {
        super.onSaveInstanceState(state);
        state.putString(STATE_FOLDER, folder);
    }

    @SuppressLint("GestureBackNavigation") // Android 13+ uses AppWindow.onBack
    @Override public void onBackPressed() {
        back();
    }

    private void back() {
        if (folder.isEmpty()) finish();
        else open(folder.contains("/") ? folder.substring(0, folder.lastIndexOf('/')) : "");
    }

    /** Shows the bar at once and the files when they arrive. */
    private void open(String path) {
        folder = path;
        LinearLayout page = page();
        ProgressBar wait = new ProgressBar(this);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(ui.dp(36), ui.dp(36));
        params.gravity = Gravity.CENTER_HORIZONTAL;
        params.topMargin = ui.dp(80);
        page.addView(wait, params);
        LunaConnect.listFiles(peer, path, (result, files) -> {
            if (!isFinishing() && !isDestroyed() && path.equals(folder)) show(result, files);
        });
    }

    private LinearLayout page() {
        String title = folder.isEmpty() ? peer.getName() : folder.substring(folder.lastIndexOf('/') + 1);
        return ui.narrow(ui.show(ui.pageBar(title, this::back, ui.iconButton(R.drawable.ic_calendar_add, R.string.link_send_file, () -> pick(this, REQUEST_FILE)))));
    }

    private void show(LinkResult result, List<RemoteFile> files) {
        LinearLayout page = page();
        if (result != LinkResult.OK || files.isEmpty()) {
            TextView note = ui.label(getString(result == LinkResult.OK ? R.string.link_files_empty : LinkActivity.problem(result)), 15, ui.secondary, false);
            note.setGravity(Gravity.CENTER);
            note.setLineSpacing(0, 1.2f);
            page.addView(note, LinkUi.below(ui.dp(80)));
            if (result != LinkResult.OK) page.addView(ui.button(R.string.link_try_again, () -> open(folder)), LinkUi.below(ui.dp(24)));
            return;
        }
        // shortcut: every row is a view; use a RecyclerView if folders with thousands of files get slow
        LinearLayout card = ui.card();
        for (RemoteFile file : files) {
            String path = folder.isEmpty() ? file.name : folder + "/" + file.name;
            CharSequence changed = DateUtils.formatDateTime(this, file.changed, DateUtils.FORMAT_SHOW_DATE | DateUtils.FORMAT_ABBREV_MONTH);
            ui.add(card, ui.row(file.isFolder ? R.drawable.ic_link_folder : R.drawable.ic_link_file, file.isFolder ? LinkUi.BLUE : ui.secondary, file.name,
                    file.isFolder ? changed : getString(R.string.link_file_detail, Formatter.formatShortFileSize(this, file.size), changed),
                    () -> { if (file.isFolder) open(path); else copy(file, path); }), true);
        }
        page.addView(card, LinkUi.below(ui.dp(8)));
    }

    private void copy(RemoteFile file, String path) {
        new IosDialog(this).title(file.name).message(R.string.link_copy_message).cancel()
                .button(R.string.link_copy, IosDialog.Style.STRONG, () -> LunaConnect.download(this, peer, path,
                        new Progress(this, getString(R.string.link_copying, file.name), this::copied))).show();
    }

    /** Copied: offers to open it. */
    private void copied(Uri file) {
        IosDialog dialog = new IosDialog(this).title(getString(R.string.link_copied)).message(R.string.link_copied_message);
        if (file == null) {
            dialog.button(R.string.link_done, IosDialog.Style.STRONG, null).show();
            return;
        }
        dialog.button(R.string.link_done, IosDialog.Style.PLAIN, null).button(R.string.link_open, IosDialog.Style.STRONG, () -> {
            try {
                startActivity(new Intent(Intent.ACTION_VIEW).setDataAndType(file, getContentResolver().getType(file))
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));
            } catch (ActivityNotFoundException e) {
                Toast.makeText(this, R.string.link_no_app, Toast.LENGTH_LONG).show();
            }
        }).show();
    }

    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQUEST_FILE && resultCode == RESULT_OK && data != null && data.getData() != null) {
            send(this, peer, folder.isEmpty() ? "Download" : folder, data.getData(), () -> open(folder));
        }
    }

    /** Lets the user pick a file to send; the answer comes to onActivityResult. */
    static void pick(Activity activity, int request) {
        activity.startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), request);
    }

    /** Sends a picked file and says when it's there. */
    static void send(Activity activity, Peer peer, String folder, Uri file, Runnable done) {
        LunaConnect.upload(activity, peer, folder, file, new Progress(activity, activity.getString(R.string.link_sending, peer.getName()), saved -> {
            Toast.makeText(activity, activity.getString(R.string.link_sent, folder), Toast.LENGTH_LONG).show();
            done.run();
        }));
    }

    /** A dialog that counts a transfer; closing it cancels. */
    private static final class Progress extends LunaConnect.Transfer {
        interface Done { void onDone(Uri file); }

        private final Activity activity;
        private final Done done;
        private final ProgressBar bar;
        private final TextView count;
        private final IosDialog dialog;
        private boolean ended;

        Progress(Activity activity, CharSequence title, Done done) {
            this.activity = activity;
            this.done = done;
            LinkUi ui = new LinkUi(activity);
            LinearLayout content = ui.column();
            bar = new ProgressBar(activity, null, android.R.attr.progressBarStyleHorizontal);
            bar.setMax(1000);
            count = ui.label("…", 13, ui.secondary, false);
            count.setGravity(Gravity.CENTER);
            content.addView(bar);
            content.addView(count, LinkUi.below(ui.dp(8)));
            dialog = new IosDialog(activity).title(title).view(content).cancel().onDismiss(() -> { if (!ended) cancel(); }).show();
        }

        @Override public void onProgress(long sent, long size) {
            bar.setProgress(size == 0 ? 1000 : (int) (sent * 1000 / size));
            count.setText(activity.getString(R.string.link_progress, Formatter.formatShortFileSize(activity, sent), Formatter.formatShortFileSize(activity, size)));
        }

        @Override public void onEnd(@NonNull LinkResult result, Uri file) {
            ended = true;
            if (activity.isDestroyed()) return;
            dialog.dismiss();
            if (result == LinkResult.OK) done.onDone(file);
            else Toast.makeText(activity, LinkActivity.problem(result), Toast.LENGTH_LONG).show();
        }
    }
}
