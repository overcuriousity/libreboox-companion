package dev.overcuriousity.libreboox.companion;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.graphics.Typeface;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import org.json.JSONArray;
import org.json.JSONObject;

/** Status, Check connections and Unenroll. Native operations live in the process-owned coordinator. */
public final class MainActivity extends Activity implements Coordinator.Observer {
    private Coordinator coordinator;
    private LinearLayout content;
    private TextView operation, connectionStatus;
    private String page = "home", rendered = "";
    private boolean foreground;
    private AlertDialog dialog;

    @Override public void onCreate(Bundle saved) {
        super.onCreate(saved);
        coordinator = Coordinator.get(this);
        if (saved != null) page = saved.getString("page", "home");
        ScrollView scroll = new ScrollView(this);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(20); root.setPadding(pad, pad, pad, pad);
        // Android 15 draws edge to edge: keep content clear of the status and navigation bars.
        scroll.setOnApplyWindowInsetsListener((view, insets) -> {
            android.graphics.Insets bars = insets.getInsets(android.view.WindowInsets.Type.systemBars() | android.view.WindowInsets.Type.displayCutout());
            root.setPadding(pad + bars.left, pad + bars.top, pad + bars.right, pad + bars.bottom);
            return insets;
        });
        scroll.addView(root); setContentView(scroll);
        TextView title = new TextView(this); title.setText(R.string.app_name); title.setTextSize(30); root.addView(title);
        connectionStatus = new TextView(this); connectionStatus.setTextSize(19); connectionStatus.setPadding(0, pad, 0, pad); root.addView(connectionStatus);
        operation = new TextView(this); operation.setTextSize(16); root.addView(operation);
        content = new LinearLayout(this); content.setOrientation(LinearLayout.VERTICAL); root.addView(content);
    }
    @Override protected void onResume() {
        super.onResume(); foreground = true;
        coordinator.localeChanged(getResources().getConfiguration().getLocales().toLanguageTags());
        coordinator.refresh();
        coordinator.observe(this);
    }
    @Override protected void onStop() {
        foreground = false; coordinator.detach(this);
        if (dialog != null) { dialog.dismiss(); dialog = null; }
        super.onStop();
    }
    @Override protected void onSaveInstanceState(Bundle out) { out.putString("page", page); super.onSaveInstanceState(out); }
    @Override public void onBackPressed() {
        if (!"home".equals(page)) navigate("home"); else super.onBackPressed();
    }
    private int dp(int value) { return (int)(value * getResources().getDisplayMetrics().density); }
    private void navigate(String target) {
        page = target; rendered = "";
        if ("connections".equals(target)) coordinator.loadBlockList();
        changed();
    }
    private static final int SAVE_BLOCK_LIST = 1;
    private void text(String value) {
        TextView view = new TextView(this); view.setText(value); view.setTextSize(17); view.setPadding(0, dp(8), 0, dp(8)); content.addView(view);
    }
    private void text(int resource) { text(getString(resource)); }
    private void small(String value) {
        TextView note = new TextView(this); note.setText(value); note.setTextSize(12); note.setPadding(0, dp(16), 0, dp(8)); content.addView(note);
    }
    private void button(int resource, Runnable action) {
        Button button = new Button(this); button.setText(resource); button.setAllCaps(false);
        button.setEnabled(!coordinator.busy()); button.setOnClickListener(v -> { if (!coordinator.busy()) action.run(); }); content.addView(button);
    }
    @Override public void changed() {
        if (!foreground) return;
        ConnectionState state = coordinator.connection;
        operation.setText(coordinator.busy() ? getString(coordinator.progressResource == 0 ? R.string.status_working : coordinator.progressResource) : coordinator.message);
        operation.setVisibility(operation.length() == 0 ? View.GONE : View.VISIBLE);
        if (state == null) { connectionStatus.setText(R.string.progress_checking); return; }
        if (state.screen == ConnectionState.Screen.SETUP) page = "home";
        int title = switch (state.screen) {
            case SETUP, ENROLLED -> R.string.setup_heading;
            case CONNECTED -> R.string.connected_heading;
            case SUSPENDED, ATTENTION -> R.string.attention_heading;
        };
        connectionStatus.setText(state.screen == ConnectionState.Screen.SETUP || state.server.isEmpty() ? getString(title) : getString(R.string.heading_server, getString(title), state.server));
        String key = page + state.screen + state.snapshot + coordinator.busy() + coordinator.endpointError + coordinator.statusError + coordinator.usbDebuggingStillOn + System.identityHashCode(coordinator.connectionRows) + System.identityHashCode(coordinator.blockHosts);
        if (key.equals(rendered)) return;
        rendered = key; content.removeAllViews();
        if ("connections".equals(page)) { button(R.string.back_home, () -> navigate("home")); connections(); blockList(); }
        else home(state);
    }
    private void home(ConnectionState state) {
        if (coordinator.usbDebuggingStillOn) text(R.string.usb_debugging_still_on);
        switch (state.screen) {
            case SETUP, ENROLLED -> text(R.string.setup_by_usb);
            case CONNECTED -> {
                text(getString(R.string.sync_summary, flag(state, "notes"), flag(state, "reader")));
                settings(state);
            }
            case SUSPENDED -> text(R.string.attention_suspended);
            case ATTENTION -> text(R.string.attention_explanation);
        }
        if (state.snapshot.optBoolean("settingsRestoreFailed")) text(R.string.settings_restore_failed);
        if (!coordinator.statusError.isEmpty()) text(coordinator.statusError);
        if (!coordinator.endpointError.isEmpty()) text(coordinator.endpointError);
        if (state.screen != ConnectionState.Screen.SETUP && state.screen != ConnectionState.Screen.ENROLLED)
            button(R.string.check_connections, () -> navigate("connections"));
        if (state.canRestore || state.canEndSuspension) button(R.string.button_unenroll, this::confirmUnenroll);
        small(getString(R.string.disclaimer));
    }
    /** Time server and connectivity check: libreboox's value and whether the tablet uses it. */
    private void settings(ConnectionState state) {
        JSONObject s = state.snapshot.optJSONObject("settings");
        if (s == null) return;
        JSONObject desired = s.optJSONObject("desired");
        JSONArray differing = s.optJSONArray("differing");
        String differs = differing == null ? "[]" : differing.toString();
        if (desired != null && desired.has(TabletSettings.NTP)) {
            boolean ok = !differs.contains("\"" + TabletSettings.NTP + "\"");
            text(getString(R.string.status_time_server, desired.optString(TabletSettings.NTP).replace("ntp://", "").replace("|", ", "), getString(ok ? R.string.setting_applied : R.string.setting_differs)));
        }
        if (desired != null && desired.has(TabletSettings.CAPTIVE)) {
            boolean ok = !differs.contains("\"" + TabletSettings.CAPTIVE + "\"");
            text(getString(R.string.status_check, getString(ok ? R.string.setting_applied : R.string.setting_differs)));
        }
        if (!s.optBoolean("permission")) text(R.string.settings_no_permission);
        else if (!state.settingsAttention.isEmpty())
            text(getString(R.string.settings_attention, String.join(", ", state.settingsAttention)));
    }
    private String flag(ConnectionState state, String key) {
        JSONObject flags = state.snapshot.optJSONObject("flags");
        String value = flags == null ? "" : flags.optString(key);
        return getString("true".equals(value) ? R.string.sync_on : "false".equals(value) ? R.string.sync_paused : R.string.state_unknown);
    }
    private void confirmUnenroll() {
        dialog = new AlertDialog.Builder(this).setTitle(R.string.dialog_unenroll_title).setMessage(R.string.dialog_unenroll_message)
            .setPositiveButton(R.string.button_unenroll, (d, w) -> coordinator.unenroll())
            .setNegativeButton(R.string.action_cancel, null).create();
        dialog.setOnDismissListener(d -> dialog = null);
        dialog.show();
    }
    /** The hosts to block on the tablet, with Copy and Save as file. */
    private void blockList() {
        TextView head = new TextView(this); head.setText(R.string.block_list_heading); head.setTextSize(22); head.setPadding(0, dp(24), 0, dp(4)); content.addView(head);
        text(R.string.block_list_explanation);
        java.util.List<String> hosts = coordinator.blockHosts;
        if (hosts == null) { button(R.string.block_list_load, coordinator::loadBlockList); return; }
        if (coordinator.blockHidesSettingHosts) text(R.string.block_list_setting_hosts_hidden);
        TextView list = new TextView(this); list.setText(BlockList.text(hosts)); list.setTypeface(Typeface.MONOSPACE); list.setTextSize(15);
        list.setTextIsSelectable(true); list.setPadding(0, dp(8), 0, dp(8)); content.addView(list);
        button(R.string.block_list_copy, () -> {
            ClipboardManager clip = getSystemService(ClipboardManager.class);
            clip.setPrimaryClip(ClipData.newPlainText(getString(R.string.block_list_heading), BlockList.text(hosts)));
            coordinator.showMessage(getString(R.string.block_list_copied));
        });
        button(R.string.block_list_save, () -> {
            Intent save = new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                .setType("text/plain").putExtra(Intent.EXTRA_TITLE, "libreboox-blocklist.txt");
            startActivityForResult(save, SAVE_BLOCK_LIST);
        });
    }
    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        java.util.List<String> hosts = coordinator.blockHosts;
        if (request != SAVE_BLOCK_LIST || result != RESULT_OK || data == null || data.getData() == null || hosts == null) return;
        try (java.io.OutputStream out = getContentResolver().openOutputStream(data.getData(), "wt")) {
            if (out == null) throw new java.io.IOException("no stream");
            out.write(BlockList.text(hosts).getBytes(java.nio.charset.StandardCharsets.UTF_8));
            coordinator.showMessage(getString(R.string.block_list_saved));
        } catch (Exception e) { coordinator.showMessage(getString(R.string.block_list_save_failed)); }
    }
    // libreboox's judgement of the last measurement: one block per row, its lines, and how it is set.
    private void connections() {
        text(R.string.connections_explanation);
        button(R.string.check_connections, coordinator::checkConnections);
        JSONArray rows = coordinator.connectionRows;
        if (rows == null) { text(R.string.connections_not_checked); return; }
        int ok = 0, warn = 0, fail = 0;
        for (int i = 0; i < rows.length(); i++) {
            String s = rows.optJSONObject(i) == null ? "" : rows.optJSONObject(i).optString("state");
            if ("ok".equals(s)) ok++; else if ("warn".equals(s)) warn++; else if ("fail".equals(s)) fail++;
        }
        text(getString(R.string.connections_summary, ok, warn, fail));
        for (int i = 0; i < rows.length(); i++) {
            JSONObject row = rows.optJSONObject(i);
            if (row == null) continue;
            TextView head = new TextView(this);
            head.setText(getString(R.string.connections_row, row.optString("label"), getString(stateText(row.optString("state")))));
            head.setTextSize(18); head.setPadding(0, dp(16), 0, dp(4)); content.addView(head);
            JSONArray lines = row.optJSONArray("lines");
            StringBuilder body = new StringBuilder();
            for (int j = 0; lines != null && j < lines.length(); j++) {
                JSONObject l = lines.optJSONObject(j);
                if (l == null) continue;
                if (body.length() > 0) body.append('\n');
                body.append(getString(R.string.connections_line, getString(stateText(l.optString("state"))), l.optString("text")));
            }
            if (body.length() > 0) text(body.toString());
            String how = row.optString("how");
            if (!how.isEmpty()) {
                TextView note = new TextView(this); note.setText(getString(R.string.connections_how, how)); note.setTextSize(14);
                note.setPadding(0, 0, 0, dp(8)); content.addView(note);
            }
        }
    }
    private static int stateText(String state) {
        return switch (state) {
            case "ok" -> R.string.connection_state_ok;
            case "warn" -> R.string.connection_state_check;
            case "fail" -> R.string.connection_state_wrong;
            default -> R.string.connection_state_info;
        };
    }
}
