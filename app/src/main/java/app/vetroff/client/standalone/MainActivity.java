package app.vetroff.client.standalone;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.BroadcastReceiver;
import android.content.ClipDescription;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.VpnService;
import android.os.Build;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.WindowInsets;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONException;

public final class MainActivity extends Activity {
    private static final int VPN_PERMISSION = 100;
    private static final int BACKGROUND = Color.rgb(16, 23, 25);
    private static final int SURFACE = Color.rgb(28, 41, 43);
    private static final int ACTIVE = Color.rgb(39, 67, 63);
    private static final int TEXT = Color.rgb(233, 246, 243);
    private static final int SECONDARY = Color.rgb(167, 193, 188);
    private static final int ACCENT = Color.rgb(131, 228, 207);

    private ProfileStore profiles;
    private LinearLayout body;
    private String pendingProfile;
    private boolean launching;
    private final BroadcastReceiver tunnelEvents = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            launching = false;
            render();
        }
    };

    @Override public void onCreate(Bundle saved) {
        super.onCreate(saved);
        profiles = new ProfileStore(this);
        if (saved != null) pendingProfile = saved.getString("pendingProfile");

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setBackgroundColor(BACKGROUND);
        body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(20), dp(24), dp(20), dp(20));
        scroll.addView(body);
        scroll.setOnApplyWindowInsetsListener((view, insets) -> {
            if (Build.VERSION.SDK_INT >= 30) {
                var bars = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                view.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            }
            return insets;
        });
        setContentView(scroll);
    }

    @Override protected void onStart() {
        super.onStart();
        launching = false;
        IntentFilter filter = new IntentFilter(TunnelService.STATE_CHANGED);
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(tunnelEvents, filter, Context.RECEIVER_NOT_EXPORTED);
        else registerReceiver(tunnelEvents, filter);
        render();
    }

    @Override protected void onStop() {
        unregisterReceiver(tunnelEvents);
        super.onStop();
    }

    @Override protected void onSaveInstanceState(Bundle out) {
        out.putString("pendingProfile", pendingProfile);
        super.onSaveInstanceState(out);
    }

    private void render() {
        body.removeAllViews();
        body.addView(label("VetrOFF", 30, TEXT, true));
        gap(body, 20);

        TunnelService.Status status = TunnelService.status;
        boolean busy = launching || status == TunnelService.Status.STARTING || status == TunnelService.Status.STOPPING;
        boolean ready = status == TunnelService.Status.READY;
        boolean editable = !busy && !ready;
        ProfileStore.Profile selected = profiles.get(profiles.selection());

        LinearLayout connection = card(body, SURFACE);
        connection.addView(label("VPN", 13, ACCENT, true));
        gap(connection, 8);
        String message = switch (status) {
            case IDLE -> launching ? "Запуск…" : "Отключено";
            case STARTING -> "Запуск…";
            case READY -> "Туннель запущен";
            case STOPPING -> "Отключение…";
            case FAILED -> "Не удалось запустить VPN";
        };
        connection.addView(label(message, 25, TEXT, true));
        gap(connection, 8);
        if (ready) connection.addView(label("VPN-интерфейс активен. Доступность сервера ещё не проверена.", 15, SECONDARY, false));
        else if (status == TunnelService.Status.FAILED) connection.addView(label("Проверьте настройки профиля и разрешение Android на запуск VPN.", 15, SECONDARY, false));
        else if (selected == null) connection.addView(label("Добавьте профиль для подключения.", 15, SECONDARY, false));
        else connection.addView(label(selected.name(), 15, SECONDARY, false));

        gap(connection, 16);
        Button connect = button(ready ? "Отключить" : "Подключить", true);
        connect.setEnabled(!busy && (ready || selected != null));
        connect.setOnClickListener(v -> {
            if (ready) startService(new Intent(this, TunnelService.class).setAction(TunnelService.STOP));
            else if (selected != null) requestVpn(selected.id());
        });
        connection.addView(connect);

        gap(body, 26);
        body.addView(label("Профили", 21, TEXT, true));
        gap(body, 12);
        for (ProfileStore.Profile profile : profiles.list()) {
            boolean active = selected != null && selected.id().equals(profile.id());
            LinearLayout row = card(body, active ? ACTIVE : SURFACE);
            row.addView(label(profile.name(), 18, TEXT, true));
            gap(row, 4);
            row.addView(label(profile.protocol().label + (active ? " · Выбран" : ""), 14, SECONDARY, false));
            row.setEnabled(editable);
            row.setOnClickListener(v -> {
                profiles.select(profile.id());
                render();
            });
            row.setOnLongClickListener(v -> {
                profileActions(profile);
                return true;
            });
            if (editable) {
                Button edit = button("Изменить", false);
                edit.setOnClickListener(v -> profileActions(profile));
                row.addView(edit);
            }
            gap(body, 8);
        }
        Button add = button("Добавить профиль", false);
        add.setEnabled(editable);
        add.setOnClickListener(v -> editProfile(null));
        body.addView(add);
    }

    private void requestVpn(String id) {
        pendingProfile = id;
        Intent permission = VpnService.prepare(this);
        if (permission == null) startTunnel();
        else startActivityForResult(permission, VPN_PERMISSION);
    }

    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != VPN_PERMISSION) return;
        if (resultCode == RESULT_OK) startTunnel();
        else pendingProfile = null;
    }

    private void startTunnel() {
        if (pendingProfile == null) return;
        Intent start = new Intent(this, TunnelService.class).putExtra(TunnelService.PROFILE, pendingProfile);
        pendingProfile = null;
        try {
            startForegroundService(start);
            launching = true;
        } catch (IllegalStateException | SecurityException e) {
            toast("Android не разрешил запуск VPN.");
        }
        render();
    }

    private void profileActions(ProfileStore.Profile profile) {
        new AlertDialog.Builder(this).setTitle(profile.name())
            .setItems(new String[] { "Редактировать", "Удалить" }, (dialog, choice) -> {
                if (choice == 0) editProfile(profile);
                else new AlertDialog.Builder(this).setTitle("Удалить профиль?")
                    .setMessage(profile.name()).setNegativeButton("Отмена", null)
                    .setPositiveButton("Удалить", (confirm, which) -> {
                        try {
                            profiles.delete(profile.id());
                            render();
                        } catch (JSONException e) {
                            toast("Не удалось удалить профиль.");
                        }
                    }).show();
            }).show();
    }

    private void editProfile(ProfileStore.Profile profile) {
        LinearLayout fields = new LinearLayout(this);
        fields.setOrientation(LinearLayout.VERTICAL);
        fields.setPadding(dp(20), 0, dp(20), 0);

        EditText name = new EditText(this);
        name.setHint("Название");
        name.setSingleLine();
        fields.addView(name);

        Protocol[] protocols = Protocol.values();
        String[] protocolNames = new String[protocols.length];
        for (int i = 0; i < protocols.length; i++) protocolNames[i] = protocols[i].label;
        Spinner selector = new Spinner(this);
        selector.setContentDescription("Протокол");
        ArrayAdapter<String> options = new ArrayAdapter<>(this,
            android.R.layout.simple_spinner_item, protocolNames);
        options.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        selector.setAdapter(options);
        selector.setSelection(profile == null ? 0 : profile.protocol().ordinal());
        fields.addView(selector);

        EditText link = new EditText(this);
        link.setMaxLines(5);
        link.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE
            | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        link.setTransformationMethod(android.text.method.PasswordTransformationMethod.getInstance());
        selector.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                link.setHint(protocols[position].hint);
                link.setError(null);
            }

            @Override public void onNothingSelected(AdapterView<?> parent) {}
        });
        fields.addView(link);
        if (profile != null) {
            name.setText(profile.name());
            link.setText(profile.link());
        }

        Button paste = button("Вставить из буфера", false);
        paste.setOnClickListener(v -> {
            ClipboardManager clipboard = getSystemService(ClipboardManager.class);
            ClipDescription description = clipboard.getPrimaryClipDescription();
            if (description == null || !description.hasMimeType("text/*")) return;
            var clip = clipboard.getPrimaryClip();
            if (clip == null || clip.getItemCount() == 0) return;
            CharSequence value = clip.getItemAt(0).getText();
            if (value != null) link.setText(value);
        });
        fields.addView(paste);

        AlertDialog dialog = new AlertDialog.Builder(this)
            .setTitle(profile == null ? "Добавить профиль" : "Изменить профиль")
            .setView(fields).setNegativeButton("Отмена", null).setPositiveButton("Сохранить", null).create();
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String address = link.getText().toString().trim();
            String title = name.getText().toString().trim();
            Protocol protocol = protocols[selector.getSelectedItemPosition()];
            if (!protocol.accepts(address)) {
                link.setError(protocol.hint);
                return;
            }
            try {
                profiles.save(profile == null ? null : profile.id(), title.isEmpty() ? protocol.label : title, protocol, address);
                dialog.dismiss();
                render();
            } catch (JSONException e) {
                toast("Не удалось сохранить профиль.");
            }
        });
    }

    private LinearLayout card(LinearLayout parent, int color) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(round(color, 24));
        card.setPadding(dp(18), dp(16), dp(18), dp(16));
        parent.addView(card);
        return card;
    }

    private TextView label(String value, int size, int color, boolean bold) {
        TextView text = new TextView(this);
        text.setText(value);
        text.setTextSize(size);
        text.setTextColor(color);
        if (bold) text.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        return text;
    }

    private Button button(String value, boolean primary) {
        Button button = new Button(this);
        button.setAllCaps(false);
        button.setText(value);
        button.setTextColor(primary ? BACKGROUND : ACCENT);
        button.setMinHeight(dp(48));
        button.setGravity(Gravity.CENTER);
        if (primary) button.setBackground(round(ACCENT, 16));
        return button;
    }

    private GradientDrawable round(int color, int radius) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(color);
        shape.setCornerRadius(dp(radius));
        return shape;
    }

    private void gap(LinearLayout target, int height) {
        target.addView(new View(this), new LinearLayout.LayoutParams(1, dp(height)));
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private void toast(String message) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show();
    }
}
