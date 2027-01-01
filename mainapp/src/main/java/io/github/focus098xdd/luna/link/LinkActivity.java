package io.github.focus098xdd.luna.link;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.drawable.BitmapDrawable;
import android.os.Build;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;

import com.example.luna.common.Peer;
import com.example.luna.feature.link.LinkInvite;
import com.example.luna.feature.link.LinkNode;
import com.example.luna.feature.link.LinkResult;
import com.example.luna.feature.link.LinkStatus;
import com.example.luna.feature.link.LunaConnect;
import com.example.luna.feature.link.QrCodes;
import com.example.luna.feature.link.ScanActivity;

import io.github.focus098xdd.luna.AssistiveTouchService;
import io.github.focus098xdd.luna.R;
import io.github.focus098xdd.luna.ui.AppWindow;
import io.github.focus098xdd.luna.ui.IosDialog;
import io.github.focus098xdd.luna.ui.LunaTheme;

import java.util.List;

/**
 * The LunaConnect app: one linked device at a time with its battery, network and what can be done with it, and
 * pages to link another device and to choose what this one shares. The link itself ({@link LunaConnect}) runs with
 * the home screen, in the same process, whether or not this is open.
 */
@SuppressWarnings("deprecation") // a plain Activity has no other way to get a result
public final class LinkActivity extends Activity {
    private static final int REQUEST_PERMISSION = 1;
    private static final int REQUEST_SCAN = 2;
    private static final int REQUEST_FILE = 3;
    private static final int REQUEST_FILES_PERMISSION = 4;
    private static final float WIDE_DP = 700f;
    private static final long REFRESH_MS = 15_000;

    private enum Page { DEVICE, ADD, SELF }

    private LinkUi ui;
    private Page shown = Page.DEVICE;
    /** The id of the device shown; the first linked one when it's gone. */
    private String chosen;
    private LinearLayout content;
    private final Runnable check = this::checkPeers;

    @Override protected void attachBaseContext(Context base) {
        super.attachBaseContext(base);
        applyOverrideConfiguration(LunaTheme.override(base));
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        ui = new LinkUi(this);
        LunaConnect.sync(this); // the home screen may not have run yet
        AppWindow.onBack(this, this::back);
        open(Page.DEVICE);
    }

    @Override protected void onResume() {
        super.onResume();
        if (ui.dark != LunaTheme.isDark(this)) { // changed in Luna Settings meanwhile
            recreate();
            return;
        }
        LunaConnect.listener = this::refresh;
        LunaConnect.sync(this); // a permission may have changed in Android's settings
        build();
        checkPeers();
    }

    /** Stops looking for devices while nobody can see them. */
    @Override protected void onPause() {
        content.removeCallbacks(check);
        LunaConnect.listener = null;
        LunaConnect.stopSearch();
        if (linkCodeDialog != null) linkCodeDialog.dismiss();
        super.onPause();
    }

    /** Turned, or the window changed its size. */
    @Override public void onConfigurationChanged(@NonNull Configuration configuration) {
        super.onConfigurationChanged(configuration);
        open(shown);
    }

    @SuppressLint("GestureBackNavigation") // Android 13+ uses AppWindow.onBack
    @Override public void onBackPressed() {
        back();
    }

    private void back() {
        if (shown == Page.DEVICE) finish();
        else open(Page.DEVICE);
    }

    /** Battery and network change: asks again now and then. */
    private void checkPeers() {
        LunaConnect.checkPeers();
        content.removeCallbacks(check);
        content.postDelayed(check, REFRESH_MS);
    }

    @Override public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions, @NonNull int[] results) {
        super.onRequestPermissionsResult(requestCode, permissions, results);
        if (requestCode == REQUEST_FILES_PERMISSION) LunaConnect.setSharesFiles(this, LunaConnect.canUseFiles(this));
        LunaConnect.sync(this);
        build();
    }

    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQUEST_FILES_PERMISSION) LunaConnect.setSharesFiles(this, LunaConnect.canUseFiles(this));
        if (resultCode != RESULT_OK || data == null) return;
        if (requestCode == REQUEST_FILE && data.getData() != null) {
            Peer peer = device();
            if (peer != null) FilesActivity.send(this, peer, "Download", data.getData(), () -> { });
        }
        String text = requestCode == REQUEST_SCAN ? data.getStringExtra(ScanActivity.EXTRA_TEXT) : null;
        LinkInvite invite = text == null ? null : LinkInvite.parse(text);
        if (invite != null) confirmLink(invite);
    }

    // ---- Pages ----

    /** Something changed in LunaConnect. */
    private void refresh() {
        if (isFinishing()) return;
        if (linkCodeDialog != null && !LunaConnect.isOffered(linkInvite)) {
            linkCodeDialog.dismiss();
            shown = Page.DEVICE; // the new device is there now
            chosen = null;
            List<Peer> peers = LunaConnect.peers();
            if (!peers.isEmpty()) chosen = peers.get(peers.size() - 1).getId();
            open(shown);
        } else {
            build();
        }
    }

    private void open(Page page) {
        if (content != null) content.removeCallbacks(check);
        shown = page;
        View bar;
        if (page == Page.DEVICE) {
            TextView self = ui.label(LunaConnect.deviceName(this).substring(0, 1).toUpperCase(java.util.Locale.ROOT), 14, Color.WHITE, true);
            self.setGravity(Gravity.CENTER);
            self.setBackground(ui.shape(LinkUi.RED, 16));
            FrameLayout avatar = new FrameLayout(this);
            avatar.addView(self, new FrameLayout.LayoutParams(ui.dp(32), ui.dp(32), Gravity.CENTER));
            avatar.setContentDescription(getString(R.string.link_self));
            avatar.setOnClickListener(view -> open(Page.SELF));
            bar = ui.topBar(ui.iconButton(R.drawable.ic_link_menu, R.string.link_devices, this::showDevices), ui.wordmark(), avatar);
        } else {
            bar = ui.pageBar(getString(page == Page.ADD ? R.string.settings_link_add : R.string.link_self), this::back, null);
        }
        content = ui.show(bar);
        build();
        content.postDelayed(check, REFRESH_MS);
    }

    private void build() {
        content.removeAllViews();
        if (LunaConnect.isRunning()) LunaConnect.startSearch(this); // also finds a linked device's new address
        else LunaConnect.stopSearch();
        if (shown == Page.ADD) buildAdd(ui.narrow(content));
        else if (shown == Page.SELF) buildSelf(ui.narrow(content));
        else buildDevice();
    }

    /** The linked device shown, or null. */
    private Peer device() {
        Peer peer = find(chosen);
        List<Peer> peers = LunaConnect.peers();
        return peer != null || peers.isEmpty() ? peer : peers.get(0);
    }

    static Peer find(String id) {
        for (Peer peer : LunaConnect.peers()) if (peer.getId().equals(id)) return peer;
        return null;
    }

    private boolean isTablet() {
        return getResources().getConfiguration().smallestScreenWidthDp >= 600;
    }

    // ---- A device ----

    private void buildDevice() {
        Peer peer = device();
        boolean ready = LunaConnect.isOn(this) && !LunaConnect.needsPermission(this);
        if (peer == null || !ready) {
            buildStart(ui.narrow(content), ready);
            return;
        }
        LunaConnect.State state = LunaConnect.state(peer);
        LinkStatus last = LunaConnect.status(peer);
        boolean there = state == LunaConnect.State.CONNECTED;
        LinkStatus status = there ? last : null; // old numbers would look like today's

        LinearLayout hero;
        LinearLayout rows;
        if (getResources().getConfiguration().screenWidthDp >= WIDE_DP) { // a tablet: the picture beside the rows
            LinearLayout both = new LinearLayout(this);
            hero = ui.column();
            rows = ui.column();
            both.addView(hero, new LinearLayout.LayoutParams(0, -2, 1.15f));
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, -2, 1);
            params.setMarginStart(ui.dp(32));
            params.topMargin = ui.dp(12);
            both.addView(rows, params);
            content.addView(both);
        } else {
            hero = ui.narrow(content);
            rows = hero;
        }

        addName(hero, peer.getName(), ui.iconButton(R.drawable.ic_link_more, R.string.link_more, () -> showMore(peer)));
        if (status != null && status.battery >= 0) {
            LinearLayout battery = new LinearLayout(this);
            battery.setGravity(Gravity.CENTER_VERTICAL);
            battery.addView(new BatteryView(this, status.battery), new LinearLayout.LayoutParams(ui.dp(24), ui.dp(12)));
            TextView percent = ui.label(getString(R.string.link_percent, status.battery), 16, ui.text, true);
            percent.setPadding(ui.dp(8), 0, 0, 0);
            battery.addView(percent);
            hero.addView(battery, LinkUi.below(ui.dp(2)));
        }
        hero.addView(ui.label(getString(status != null && status.overBluetooth ? R.string.link_over_bluetooth : stateText(state)), 14, ui.secondary, false),
                LinkUi.below(ui.dp(8)));
        addPicture(hero, last != null && last.isTablet, state != LunaConnect.State.UNREACHABLE && state != LunaConnect.State.UNLINKED);

        LinearLayout actions = new LinearLayout(this);
        addAction(actions, R.drawable.ic_link_control, R.string.link_control, true, () -> openRemote(peer));
        addAction(actions, R.drawable.ic_link_folder, R.string.link_files, false, () -> openFiles(peer));
        addAction(actions, R.drawable.ic_link_send, R.string.link_send_file, false, () -> FilesActivity.pick(this, REQUEST_FILE));
        addAction(actions, R.drawable.ic_link_hello, R.string.settings_link_hello, false, () -> sayHello(peer));
        hero.addView(actions, LinkUi.below(ui.dp(16)));

        LinearLayout card = ui.card();
        ui.add(card, ui.row(R.drawable.ic_link_control, LinkUi.RED, getString(R.string.link_control), getString(controlText(status)), () -> openRemote(peer)), true);
        ui.add(card, ui.row(R.drawable.ic_link_folder, LinkUi.ORANGE, getString(R.string.link_files),
                getString(status != null && !status.sharesFiles ? R.string.link_off_there : R.string.link_files_detail), () -> openFiles(peer)), true);
        rows.addView(card, LinkUi.below(rows == hero ? ui.dp(24) : 0));

        LinearLayout plain = ui.column();
        if (status != null) {
            ui.add(plain, ui.row(R.drawable.ic_link_battery, ui.text, getString(R.string.link_battery), status.battery < 0 ? getString(R.string.link_unknown)
                    : getString(status.charging ? R.string.link_charging : R.string.link_percent, status.battery), null), false);
            ui.add(plain, ui.row(R.drawable.ic_link_network, ui.text, getString(R.string.link_network), networkText(status), null), false);
            ui.add(plain, ui.row(R.drawable.ic_link_device, ui.text, getString(R.string.link_model), status.model, null), false);
        }
        ui.add(plain, ui.row(R.drawable.ic_settings_link, ui.text, getString(R.string.settings_link_add), null, () -> open(Page.ADD)), false);
        rows.addView(plain, LinkUi.below(ui.dp(8)));
    }

    private void addName(LinearLayout to, CharSequence name, View more) {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = ui.label(name, 28, ui.text, true);
        title.setMaxLines(1);
        title.setEllipsize(android.text.TextUtils.TruncateAt.END);
        row.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        if (more != null) {
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(ui.dp(48), ui.dp(48));
            params.setMarginEnd(-ui.dp(12)); // the dots line up with the page's edge
            row.addView(more, params);
        }
        to.addView(row, new LinearLayout.LayoutParams(-1, ui.dp(48)));
    }

    private void addPicture(LinearLayout to, boolean tablet, boolean on) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, ui.dp(236));
        params.topMargin = ui.dp(12);
        to.addView(new DeviceView(this, tablet, on), params);
    }

    /** One of the four quick actions; the first is filled. */
    private void addAction(LinearLayout to, int icon, int name, boolean filled, Runnable action) {
        ImageView button = ui.iconButton(icon, name, action);
        button.setPadding(ui.dp(14), ui.dp(12), ui.dp(14), ui.dp(12));
        if (filled) {
            button.setImageTintList(android.content.res.ColorStateList.valueOf(ui.page));
            button.setBackground(ui.shape(ui.text, 6));
        }
        if (to.getChildCount() > 0) to.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1));
        to.addView(button, new LinearLayout.LayoutParams(ui.dp(56), ui.dp(48)));
    }

    /** LunaConnect is off, or nothing is linked yet: this device's picture and the next step. */
    private void buildStart(LinearLayout to, boolean ready) {
        addName(to, LunaConnect.deviceName(this), null);
        to.addView(ui.label(getString(ready ? R.string.link_none : R.string.link_off), 14, ui.secondary, false), LinkUi.below(ui.dp(2)));
        addPicture(to, isTablet(), ready);
        boolean on = LunaConnect.isOn(this);
        to.addView(ui.button(ready ? R.string.settings_link_add : on ? R.string.settings_apple_allow : R.string.link_turn_on, () -> {
            if (ready) open(Page.ADD);
            else if (on) allowNetwork();
            else setOn(true);
        }), LinkUi.below(ui.dp(24)));
        addNote(to, on && !ready ? R.string.settings_link_permission_footer : R.string.settings_link_footer);
    }

    private void addNote(LinearLayout to, int textRes) {
        TextView note = ui.label(getString(textRes), 13, ui.secondary, false);
        note.setLineSpacing(0, 1.25f);
        to.addView(note, LinkUi.below(ui.dp(12)));
    }

    private void addHeader(LinearLayout to, int textRes) {
        to.addView(ui.label(getString(textRes), 16, ui.text, true), LinkUi.below(ui.dp(28)));
    }

    private static int stateText(LunaConnect.State state) {
        switch (state) {
            case CONNECTED: return R.string.settings_link_connected;
            case UNREACHABLE: return R.string.settings_link_unreachable;
            case UNLINKED: return R.string.settings_link_unlinked;
            default: return R.string.settings_link_checking;
        }
    }

    private static int controlText(LinkStatus status) {
        if (status != null && !status.sharesScreen) return R.string.link_off_there;
        return status != null && status.overBluetooth ? R.string.link_needs_network : R.string.link_control_detail;
    }

    private String networkText(LinkStatus status) {
        switch (status.network) {
            case "wifi": return getString(status.signal < 0 ? R.string.link_wifi
                    : status.signal >= 3 ? R.string.link_wifi_strong : status.signal == 2 ? R.string.link_wifi_fair : R.string.link_wifi_weak);
            case "mobile": return getString(R.string.link_mobile);
            case "cable": return getString(R.string.link_cable);
            default: return getString(R.string.link_no_network);
        }
    }

    private void openRemote(Peer peer) {
        startActivity(new Intent(this, RemoteActivity.class).putExtra(RemoteActivity.EXTRA_PEER, peer.getId()));
    }

    private void openFiles(Peer peer) {
        startActivity(new Intent(this, FilesActivity.class).putExtra(RemoteActivity.EXTRA_PEER, peer.getId()));
    }

    private void sayHello(Peer peer) {
        LunaConnect.sayHello(peer, result -> Toast.makeText(this,
                result == LinkResult.OK ? R.string.settings_link_hello_sent : problem(result), Toast.LENGTH_LONG).show());
    }

    private void showMore(Peer peer) {
        new IosDialog(this).title(peer.getName())
                .button(R.string.settings_link_hello, IosDialog.Style.PLAIN, () -> sayHello(peer))
                .button(R.string.settings_link_unlink, IosDialog.Style.DESTRUCTIVE, () -> LunaConnect.unlink(peer))
                .button(R.string.settings_cancel, IosDialog.Style.STRONG, null).show();
    }

    /** The menu on the left: every linked device, and linking another. */
    private void showDevices() {
        IosDialog[] dialog = new IosDialog[1];
        LinearLayout list = ui.column();
        for (Peer peer : LunaConnect.peers()) {
            LinkStatus status = LunaConnect.status(peer);
            String state = getString(stateText(LunaConnect.state(peer)));
            boolean there = LunaConnect.state(peer) == LunaConnect.State.CONNECTED;
            ui.add(list, ui.row(R.drawable.ic_link_device, ui.text, peer.getName(), !there || status == null || status.battery < 0 ? state
                    : getString(R.string.link_state_battery, state, status.battery), () -> {
                        dialog[0].dismiss();
                        chosen = peer.getId();
                        build();
                    }), false);
        }
        ui.add(list, ui.row(R.drawable.ic_settings_link, ui.text, getString(R.string.settings_link_add), null, () -> {
            dialog[0].dismiss();
            open(Page.ADD);
        }), false);
        dialog[0] = new IosDialog(this).title(getString(R.string.settings_link_linked)).view(list).cancel().show();
    }

    // ---- Linking another device ----

    /** The dialog with this device's code, and the code itself. */
    private IosDialog linkCodeDialog;
    private LinkInvite linkInvite;

    private void buildAdd(LinearLayout to) {
        if (!LunaConnect.isRunning()) { // the listener comes back here once it runs
            to.addView(ui.button(LunaConnect.isOn(this) ? R.string.settings_apple_allow : R.string.link_turn_on,
                    () -> { if (LunaConnect.isOn(this)) allowNetwork(); else setOn(true); }), LinkUi.below(ui.dp(16)));
            addNote(to, R.string.settings_link_footer);
            return;
        }
        LinearLayout ways = ui.card();
        ui.add(ways, ui.row(R.drawable.ic_link_device, LinkUi.RED, getString(R.string.settings_link_show_code), getString(R.string.link_show_detail), this::showLinkCode), true);
        ui.add(ways, ui.row(R.drawable.ic_maps_search, LinkUi.ORANGE, getString(R.string.settings_link_scan), getString(R.string.link_scan_detail),
                () -> startActivityForResult(new Intent(this, ScanActivity.class), REQUEST_SCAN)), true);
        to.addView(ways, LinkUi.below(ui.dp(8)));
        addHeader(to, R.string.settings_link_nearby);
        LinearLayout nearby = ui.card();
        for (LunaConnect.Nearby device : LunaConnect.nearby()) {
            ui.add(nearby, ui.row(R.drawable.ic_link_device, ui.text, device.name, null, () -> typeLinkCode(device)), true);
        }
        if (nearby.getChildCount() == 0) ui.add(nearby, ui.row(0, 0, getString(R.string.settings_link_searching), null, null), true);
        to.addView(nearby, LinkUi.below(ui.dp(12)));
        addNote(to, R.string.settings_link_nearby_footer);
    }

    /** Shows a new one-time code, as a QR code and as text, until it's used, expires or is closed. */
    private void showLinkCode() {
        int dialogText = getColor(R.color.menu_text);
        LinkInvite invite = LunaConnect.showCode();
        if (invite == null) return;
        linkInvite = invite;
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setGravity(Gravity.CENTER_HORIZONTAL);
        if (!invite.getAddresses().isEmpty()) {
            ImageView qr = new ImageView(this);
            BitmapDrawable picture = new BitmapDrawable(getResources(), QrCodes.picture(invite.toString()));
            picture.setFilterBitmap(false); // sharp squares
            qr.setImageDrawable(picture);
            qr.setScaleType(ImageView.ScaleType.FIT_CENTER);
            qr.setContentDescription(getString(R.string.settings_link_qr));
            content.addView(qr, new LinearLayout.LayoutParams(ui.dp(220), ui.dp(220)));
        }
        TextView code = ui.label(LunaConnect.forDisplay(invite.getCode()), 28, dialogText, true);
        code.setGravity(Gravity.CENTER);
        code.setPadding(0, ui.dp(14), 0, ui.dp(10));
        content.addView(code);
        TextView help = ui.label(getString(R.string.settings_link_code_help), 13, ui.secondary, false);
        help.setGravity(Gravity.CENTER);
        content.addView(help);
        Runnable expire = this::refresh;
        linkCodeDialog = new IosDialog(this).view(content).cancel().onDismiss(() -> {
            content.removeCallbacks(expire);
            linkCodeDialog = null;
            LunaConnect.cancelCode();
        }).show();
        content.postDelayed(expire, LinkNode.OFFER_MILLIS + 500);
    }

    /** Asks for the code that a device nearby shows. */
    private void typeLinkCode(LunaConnect.Nearby device) {
        IosDialog dialog = new IosDialog(this);
        dialog.title(getString(R.string.settings_link_with, device.name))
                .message(R.string.settings_link_type_help)
                .input(getString(R.string.settings_link_code_hint), null,
                        InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS)
                .cancel()
                .button(R.string.settings_link_action, IosDialog.Style.STRONG,
                        () -> LunaConnect.link(device, dialog.text(), this::showLinkResult)).show();
    }

    /** Why something with the other device didn't work. */
    static int problem(LinkResult result) {
        switch (result) {
            case WRONG_CODE: return R.string.settings_link_wrong_code;
            case NO_CODE: return R.string.settings_link_no_code;
            case UNREACHABLE: return R.string.settings_link_not_reached;
            case REFUSED: return R.string.link_refused;
            case NEEDS_NETWORK: return R.string.link_needs_network;
            case UNLINKED: return R.string.link_not_linked;
            default: return R.string.link_failed;
        }
    }

    /** Says why linking failed; LunaConnect itself announces a new link. */
    private void showLinkResult(LinkResult result) {
        if (result == LinkResult.OK) {
            List<Peer> peers = LunaConnect.peers();
            chosen = peers.isEmpty() ? null : peers.get(peers.size() - 1).getId();
            open(Page.DEVICE);
            checkPeers();
        } else {
            Toast.makeText(this, result == LinkResult.FAILED ? R.string.settings_link_failed : problem(result), Toast.LENGTH_LONG).show();
        }
    }

    /** A scanned code links only after a question: it can come from anyone. */
    private void confirmLink(LinkInvite invite) {
        new IosDialog(this)
                .title(getString(R.string.settings_link_with, invite.getName()))
                .message(R.string.settings_link_confirm)
                .cancel()
                .button(R.string.settings_link_action, IosDialog.Style.STRONG,
                        () -> LunaConnect.link(invite, this::showLinkResult)).show();
    }

    // ---- This device ----

    private void setOn(boolean on) {
        LunaConnect.setOn(this, on);
        AssistiveTouchService.sync(this);
        if (on && LunaConnect.needsPermission(this)) allowNetwork();
        build();
    }

    private void allowNetwork() {
        requestPermissions(new String[] { Manifest.permission.ACCESS_LOCAL_NETWORK }, REQUEST_PERMISSION);
    }

    private void buildSelf(LinearLayout to) {
        addName(to, LunaConnect.deviceName(this), null);
        boolean on = LunaConnect.isOn(this);
        LinearLayout main = ui.card();
        ui.add(main, ui.switchRow(R.drawable.ic_settings_link, getString(R.string.settings_link), null, on, this::setOn), true);
        if (on && LunaConnect.needsPermission(this)) {
            ui.add(main, ui.row(R.drawable.ic_link_network, LinkUi.ORANGE, getString(R.string.settings_apple_allow), getString(R.string.settings_link_permission_footer), this::allowNetwork), true);
        }
        to.addView(main, LinkUi.below(ui.dp(12)));
        addNote(to, R.string.settings_link_footer);
        if (!on) return;

        addHeader(to, R.string.link_share);
        LinearLayout share = ui.card();
        ui.add(share, ui.switchRow(R.drawable.ic_link_folder, getString(R.string.link_files), getString(R.string.link_share_files_detail),
                LunaConnect.sharesFiles(this) && LunaConnect.canUseFiles(this), this::shareFiles), true);
        ui.add(share, ui.switchRow(R.drawable.ic_link_control, getString(R.string.link_control), getString(R.string.link_share_screen_detail),
                LunaConnect.sharesScreen(this), this::shareScreen), true);
        to.addView(share, LinkUi.below(ui.dp(12)));
        if (LunaConnect.sharesScreen(this) && LunaConnect.input == null) addNote(to, R.string.link_needs_service);

        String[] missing = LunaConnect.missingBluetoothPermissions(this);
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return;
        LinearLayout bluetooth = ui.card();
        ui.add(bluetooth, ui.row(R.drawable.ic_bluetooth_on, LinkUi.BLUE, getString(R.string.link_bluetooth),
                getString(missing.length == 0 ? R.string.link_bluetooth_ready : R.string.link_bluetooth_allow),
                missing.length == 0 ? null : () -> requestPermissions(missing, REQUEST_PERMISSION)), true);
        to.addView(bluetooth, LinkUi.below(ui.dp(16)));
        addNote(to, R.string.link_bluetooth_footer);
    }

    private void shareFiles(boolean on) {
        if (!on || LunaConnect.canUseFiles(this)) {
            LunaConnect.setSharesFiles(this, on);
            return;
        }
        build(); // off until Android allows it
        new IosDialog(this).title(getString(R.string.link_files)).message(R.string.link_files_permission).cancel()
                .button(R.string.link_continue, IosDialog.Style.STRONG, () -> {
                    Intent page = LunaConnect.filesPage(this);
                    if (page == null) requestPermissions(new String[] { Manifest.permission.WRITE_EXTERNAL_STORAGE }, REQUEST_FILES_PERMISSION);
                    else startActivityForResult(page, REQUEST_FILES_PERMISSION);
                }).show();
    }

    private void shareScreen(boolean on) {
        LunaConnect.setSharesScreen(this, on);
        AssistiveTouchService.sync(this); // it does the touches
        build();
    }
}
