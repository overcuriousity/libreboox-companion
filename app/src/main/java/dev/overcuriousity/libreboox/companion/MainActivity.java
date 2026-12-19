package dev.overcuriousity.libreboox.companion;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Typeface;
import android.net.VpnService;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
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
        TextView title = new TextView(this); title.setText(R.string.app_name); Epaper.text(title, 32, true); root.addView(title);
        connectionStatus = new TextView(this); Epaper.text(connectionStatus, 21, true); connectionStatus.setPadding(0, pad, 0, pad); root.addView(connectionStatus);
        operation = new TextView(this); Epaper.text(operation, 18, false); operation.setPadding(0, 0, 0, dp(8)); root.addView(operation);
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
        openSection = null; sectionPage = 0;
        changed();
    }
    private void text(String value) {
        TextView view = new TextView(this); view.setText(value); Epaper.text(view, 19, false); view.setPadding(0, dp(8), 0, dp(8)); content.addView(view);
    }
    private void text(int resource) { text(getString(resource)); }
    private void small(String value) {
        TextView note = new TextView(this); note.setText(value); Epaper.text(note, 16, false); note.setPadding(0, dp(24), 0, dp(8)); content.addView(note);
    }
    private void button(int resource, Runnable action) { button(resource, 8, action); }
    /** gapDp above the button: a wide gap keeps a destructive button away from the others. */
    private void button(int resource, int gapDp, Runnable action) {
        Button button = new Button(this); button.setText(resource); Epaper.button(button, gapDp);
        button.setEnabled(!coordinator.busy()); button.setOnClickListener(v -> { if (!coordinator.busy()) action.run(); }); content.addView(button);
    }
    @Override public void changed() {
        if (!foreground) return;
        ConnectionState state = coordinator.connection;
        operation.setText(coordinator.busy() ? getString(coordinator.progressResource == 0 ? R.string.status_working : coordinator.progressResource) : coordinator.message);
        operation.setVisibility(operation.length() == 0 ? View.GONE : View.VISIBLE);
        if (!coordinator.busy()) coordinator.messageShown();
        if (state == null) { connectionStatus.setText(R.string.progress_checking); return; }
        if (state.screen == ConnectionState.Screen.SETUP) page = "home";
        int title = switch (state.screen) {
            case SETUP, ENROLLED -> R.string.setup_heading;
            // Connected on the tablet, but libreboox removed it: not a connection any more.
            case CONNECTED -> coordinator.serverForgot ? R.string.attention_heading : R.string.connected_heading;
            case SUSPENDED, ATTENTION -> R.string.attention_heading;
        };
        connectionStatus.setText(state.screen == ConnectionState.Screen.SETUP || state.server.isEmpty() ? getString(title) : getString(R.string.heading_server, getString(title), state.server));
        String key = page + state.screen + state.snapshot + coordinator.busy() + coordinator.endpointError + coordinator.statusError + coordinator.usbDebugging + coordinator.serverForgot + coordinator.message + System.identityHashCode(coordinator.probeResponse) + coordinator.filterSize + filterKind() + openSection + sectionPage + coordinator.notesCounted + coordinator.notes + coordinator.filterHint;
        // The filter reports "on" a moment after the switch: look again until it has settled (no animation).
        content.removeCallbacks(settle);
        if (filterKind() != FilterState.Kind.STARTING) settleTries = 0;
        else if ("connections".equals(page) && settleTries++ < 10) content.postDelayed(settle, 1500);
        if (resumeAfterConsent && !coordinator.busy()) { resumeAfterConsent = false; coordinator.setFilter(true); }
        if (key.equals(rendered)) return;
        rendered = key; content.removeAllViews();
        if ("connections".equals(page)) { button(R.string.back_home, () -> navigate("home")); connections(); }
        else home(state);
    }
    private void home(ConnectionState state) {
        if (coordinator.usbDebugging == UsbDebugging.Notice.STILL_ON) text(R.string.usb_debugging_still_on);
        else if (coordinator.usbDebugging == UsbDebugging.Notice.ON) text(R.string.usb_debugging_on);
        switch (state.screen) {
            case SETUP, ENROLLED -> text(R.string.setup_by_usb);
            case CONNECTED -> {
                // When libreboox removed this tablet, its own text (below or in the operation line) says what to do.
                if (!coordinator.serverForgot) text(getString(R.string.sync_summary, flag(state, "notes"), flag(state, "reader")));
            }
            case SUSPENDED -> text(R.string.attention_suspended);
            case ATTENTION -> text(R.string.attention_explanation);
        }
        if (coordinator.notesCounted) {
            NoteCount notes = coordinator.notes;
            text(getString(R.string.notes_on_tablet, notes == null ? getString(R.string.state_unknown) : String.valueOf(notes.notebooks)));
        }
        if (!coordinator.statusError.isEmpty()) text(coordinator.statusError);
        // Shown once: a failed Check connections may have put the same text in the operation line.
        if (!coordinator.endpointError.isEmpty() && !coordinator.endpointError.equals(coordinator.message)) text(coordinator.endpointError);
        if (state.screen != ConnectionState.Screen.SETUP && state.screen != ConnectionState.Screen.ENROLLED && !coordinator.serverForgot) {
            if (state.screen == ConnectionState.Screen.CONNECTED && coordinator.filterHint) text(R.string.filter_hint);
            button(R.string.check_connections, () -> navigate("connections"));
        }
        if (state.canRestore || state.canEndSuspension) button(R.string.button_unenroll, 48, this::confirmUnenroll);
        small(getString(R.string.disclaimer));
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
        if (dialog.getWindow() != null) dialog.getWindow().setBackgroundDrawable(Epaper.frame(operation));
        for (int which : new int[] {AlertDialog.BUTTON_POSITIVE, AlertDialog.BUTTON_NEGATIVE}) {
            Button b = dialog.getButton(which);
            if (b != null) { Epaper.text(b, 20, true); b.setAllCaps(false); b.setMinHeight(dp(56)); b.setMinimumHeight(dp(56)); b.setMinWidth(dp(120)); }
        }
    }
    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        // Resuming after Android's consent: the refresh that onResume starts may still run, so setFilter waits for changed().
        if (request == REQUEST_VPN && result == RESULT_OK) { resumeAfterConsent = true; rendered = ""; }
    }
    private static final int REQUEST_VPN = 2, PAGE = 20;
    private boolean resumeAfterConsent;
    private JSONObject shownResponse;
    private int settleTries;
    private final Runnable settle = this::changed;
    private Overview.Group openSection;
    private int sectionPage;

    private FilterState.Kind filterKind() {
        try { return FilterControl.state(this).kind(); } catch (Exception e) { return FilterState.Kind.OFF; }
    }
    private String filterProblem(FilterState.Kind kind) {
        return switch (kind) {
            case OFF -> getString(R.string.filter_problem_off);
            case NOT_ALLOWED -> getString(R.string.filter_problem_not_allowed);
            case NO_LIST -> getString(R.string.filter_problem_no_list);
            case STARTING, ON, PAUSED_OTHER_VPN -> null;
        };
    }
    private void resumeFilter() {
        // Another VPN is (or may be) there: prepare() would take its slot. apply() pauses instead.
        if (FilterControl.vpnNetworks(this) != ResumePolicy.Vpn.NONE) { coordinator.setFilter(true); return; }
        Intent consent = VpnService.prepare(this);
        if (consent == null) coordinator.setFilter(true);
        else startActivityForResult(consent, REQUEST_VPN);
    }
    /** The filter card: what the filter is doing now, its switch, and how many hosts it blocks. */
    private void filterCard(FilterState.Kind kind) {
        boolean noted = kind == FilterState.Kind.PAUSED_OTHER_VPN || kind == FilterState.Kind.NOT_ALLOWED || kind == FilterState.Kind.NO_LIST;
        int label = switch (kind) {
            case OFF -> R.string.filter_state_off;
            case STARTING -> R.string.filter_state_starting;
            case ON -> R.string.filter_state_on;
            case PAUSED_OTHER_VPN -> R.string.filter_label_paused;
            case NOT_ALLOWED -> R.string.filter_label_not_allowed;
            case NO_LIST -> R.string.filter_label_no_list;
        };
        int note = switch (kind) {
            case PAUSED_OTHER_VPN -> R.string.filter_state_paused;
            case NOT_ALLOWED -> R.string.filter_state_not_allowed;
            default -> R.string.filter_state_no_list;
        };
        LinearLayout card = new LinearLayout(this); card.setOrientation(LinearLayout.VERTICAL);
        int p = dp(12); card.setPadding(p, p, p, p); card.setBackground(Epaper.frame(operation));
        Switch toggle = new Switch(this);
        // Shows what the filter really is, never what was tapped: the listener goes on after the state is set.
        toggle.setChecked(kind != FilterState.Kind.OFF);
        toggle.setText(label);
        Epaper.text(toggle, 22, true);
        toggle.setEnabled(!coordinator.busy());
        toggle.setOnCheckedChangeListener((v, checked) -> {
            if (coordinator.busy()) { rendered = ""; changed(); return; }
            coordinator.setFilter(checked);
            rendered = ""; changed(); // until the operation ends the switch shows the stored state
        });
        card.addView(toggle);
        if (noted) {
            TextView explanation = new TextView(this); explanation.setText(note); Epaper.text(explanation, 18, false); explanation.setPadding(0, dp(8), 0, 0); card.addView(explanation);
        }
        TextView count = new TextView(this);
        int n = coordinator.filterSize;
        count.setText(getResources().getQuantityString(R.plurals.filter_hosts_blocked, n, n)); Epaper.text(count, 18, false); count.setPadding(0, dp(8), 0, 0);
        card.addView(count);
        content.addView(card);
        if (kind == FilterState.Kind.NOT_ALLOWED) button(R.string.filter_resume, this::resumeFilter);
    }
    private void sectionButton(Overview o, Overview.Group group, int label) {
        int count = o.sections().get(group).size();
        boolean open = openSection == group;
        Button b = new Button(this);
        b.setText(getString(open ? R.string.section_open : R.string.section_closed, getString(label), count));
        Epaper.button(b, 8);
        b.setGravity(android.view.Gravity.START | android.view.Gravity.CENTER_VERTICAL);
        b.setOnClickListener(v -> { openSection = open ? null : group; sectionPage = 0; rendered = ""; changed(); });
        content.addView(b);
        if (!open) return;
        java.util.List<Overview.Entry> entries = o.sections().get(group);
        if (entries.isEmpty()) { text(R.string.section_empty); return; }
        sectionPage = Math.max(0, Math.min(sectionPage, Overview.lastPage(entries.size(), PAGE)));
        int to = Math.min(entries.size(), sectionPage * PAGE + PAGE);
        StringBuilder body = new StringBuilder();
        for (Overview.Entry e : Overview.page(entries, sectionPage, PAGE)) {
            if (body.length() > 0) body.append('\n');
            String result = Overview.NOT_MEASURABLE.equals(e.result()) ? getString(R.string.not_measurable) : e.result();
            body.append(getString(R.string.entry_line, e.host(), result));
        }
        TextView list = new TextView(this); list.setText(body); Epaper.text(list, 17, false); list.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        list.setPadding(0, dp(8), 0, dp(8)); content.addView(list);
        if (sectionPage > 0) button(R.string.page_previous, () -> { sectionPage--; rendered = ""; changed(); });
        if (to < entries.size()) button(R.string.page_next, () -> { sectionPage++; rendered = ""; changed(); });
    }
    /** Overview C: the filter card, libreboox's verdict on the last measurement, problems by name, folded lists. */
    private void connections() {
        FilterState.Kind kind = filterKind();
        filterCard(kind);
        JSONObject response = coordinator.probeResponse;
        if (response != shownResponse) { shownResponse = response; openSection = null; sectionPage = 0; }
        if (response == null) {
            text(R.string.connections_not_checked);
            button(R.string.check_now, coordinator::checkConnections);
            return;
        }
        Overview o = Overview.from(response, kind, coordinator.probeAt, this::filterProblem);
        TextView verdict = new TextView(this); verdict.setText(o.allGood() ? R.string.verdict_ok : R.string.verdict_problems);
        Epaper.text(verdict, 22, true); verdict.setPadding(0, dp(24), 0, dp(4)); content.addView(verdict);
        String when = android.text.format.DateUtils.formatDateTime(this, o.checkedAt(), android.text.format.DateUtils.isToday(o.checkedAt())
            ? android.text.format.DateUtils.FORMAT_SHOW_TIME : android.text.format.DateUtils.FORMAT_SHOW_TIME | android.text.format.DateUtils.FORMAT_SHOW_DATE);
        text(getString(android.text.format.DateUtils.isToday(o.checkedAt()) ? R.string.connections_checked_today : R.string.connections_checked_at, when));
        button(R.string.check_again, coordinator::checkConnections);
        TextView head = new TextView(this); head.setText(R.string.problems_heading); Epaper.text(head, 20, true); head.setPadding(0, dp(16), 0, dp(4)); content.addView(head);
        if (o.problems().isEmpty()) text(o.allGood() ? R.string.problems_none : R.string.problems_unnamed);
        for (String problem : o.problems()) text(getString(R.string.problem_line, problem));
        sectionButton(o, Overview.Group.BLOCKED, R.string.section_blocked);
        sectionButton(o, Overview.Group.LIBREBOOX, R.string.section_libreboox);
        sectionButton(o, Overview.Group.CUSTOM, R.string.section_custom);
        sectionButton(o, Overview.Group.NOT_FILTERED, R.string.section_not_filtered);
    }
}
