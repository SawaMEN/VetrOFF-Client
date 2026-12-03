package app.vetroff.client.standalone;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.BroadcastReceiver;
import android.content.ClipDescription;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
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

import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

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
    private boolean loadingSubscription;
    private final ExecutorService subscriptionWorker = Executors.newSingleThreadExecutor();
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
        if (saved == null) importShared(getIntent());
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        importShared(intent);
    }

    @Override protected void onDestroy() {
        subscriptionWorker.shutdownNow();
        super.onDestroy();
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
        boolean editable = !busy && !ready && !loadingSubscription;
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
        connect.setEnabled(!busy && !loadingSubscription && (ready || selected != null));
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
            if (editable && profile.subscription().isEmpty()) {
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

        gap(body, 24);
        body.addView(label("Подписки", 21, TEXT, true));
        gap(body, 12);
        for (ProfileStore.Subscription subscription : profiles.subscriptions()) {
            LinearLayout row = card(body, SURFACE);
            row.addView(label(subscription.name(), 18, TEXT, true));
            Button manage = button("Управление", false);
            manage.setEnabled(editable);
            manage.setOnClickListener(v -> subscriptionActions(subscription));
            row.addView(manage);
            gap(body, 8);
        }
        Button subscribe = button(loadingSubscription ? "Загрузка подписки…" : "Добавить подписку", false);
        subscribe.setEnabled(editable);
        subscribe.setOnClickListener(v -> subscriptionDialog(""));
        body.addView(subscribe);

        gap(body, 12);
        Button routing = button("Приложения вне VPN", false);
        routing.setEnabled(editable);
        routing.setOnClickListener(v -> routingDialog());
        body.addView(routing);
        Button journal = button("Журнал подключения", false);
        journal.setOnClickListener(v -> new AlertDialog.Builder(this).setTitle("Журнал подключения")
            .setMessage(TunnelLog.text()).setPositiveButton("Закрыть", null).show());
        body.addView(journal);
    }

    private void routingDialog() {
        Intent launcher = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
        PackageManager manager = getPackageManager();
        Map<String, String> labels = new LinkedHashMap<>();
        for (ResolveInfo activity : manager.queryIntentActivities(launcher, 0)) {
            String name = activity.activityInfo.packageName;
            if (!name.equals(getPackageName())) labels.putIfAbsent(name, activity.loadLabel(manager).toString());
        }
        List<Map.Entry<String, String>> apps = new ArrayList<>(labels.entrySet());
        apps.sort(Comparator.comparing(Map.Entry::getValue, String.CASE_INSENSITIVE_ORDER));
        String[] choices = new String[apps.size()];
        boolean[] checked = new boolean[apps.size()];
        Set<String> excluded = profiles.bypassPackages();
        for (int i = 0; i < apps.size(); i++) {
            choices[i] = apps.get(i).getValue();
            checked[i] = excluded.contains(apps.get(i).getKey());
        }
        new AlertDialog.Builder(this).setTitle("Приложения вне VPN")
            .setMultiChoiceItems(choices, checked, (dialog, index, enabled) -> {
                String name = apps.get(index).getKey();
                if (enabled) excluded.add(name);
                else excluded.remove(name);
            })
            .setNegativeButton("Отмена", null)
            .setPositiveButton("Сохранить", (dialog, which) -> profiles.setBypassPackages(excluded)).show();
    }

    private void importShared(Intent intent) {
        if (intent == null || !Intent.ACTION_SEND.equals(intent.getAction())) return;
        String text = intent.getStringExtra(Intent.EXTRA_TEXT);
        if (text == null || loadingSubscription || TunnelService.status == TunnelService.Status.READY
            || TunnelService.status == TunnelService.Status.STARTING || TunnelService.status == TunnelService.Status.STOPPING) return;
        String value = text.trim();
        if (value.length() <= 65536 && SubscriptionImport.acceptsUrl(value)) {
            subscriptionDialog(value);
            return;
        }
        List<SubscriptionImport.Entry> entries = SubscriptionImport.parse(value);
        if (entries.isEmpty()) {
            toast("Формат профиля не распознан.");
            return;
        }
        new AlertDialog.Builder(this).setTitle("Импорт профилей")
            .setMessage("Профилей к импорту: " + entries.size()).setNegativeButton("Отмена", null)
            .setPositiveButton("Импортировать", (dialog, which) -> {
                try {
                    profiles.importEntries(entries);
                    render();
                } catch (JSONException e) {
                    toast("Не удалось сохранить профили.");
                }
            }).show();
    }

    private void subscriptionDialog(String url) {
        LinearLayout fields = new LinearLayout(this);
        fields.setOrientation(LinearLayout.VERTICAL);
        fields.setPadding(dp(20), 0, dp(20), 0);
        EditText name = new EditText(this);
        name.setHint("Название");
        name.setSingleLine();
        fields.addView(name);
        EditText address = new EditText(this);
        address.setHint("HTTPS-ссылка на подписку");
        address.setSingleLine();
        address.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        address.setText(url);
        fields.addView(address);
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle("Добавить подписку").setView(fields)
            .setNegativeButton("Отмена", null).setPositiveButton("Загрузить", null).create();
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String source = address.getText().toString().trim();
            if (source.length() > 65536 || !SubscriptionImport.acceptsUrl(source)) {
                address.setError("Нужна корректная HTTPS-ссылка.");
                return;
            }
            String title = name.getText().toString().trim();
            dialog.dismiss();
            refresh(new ProfileStore.Subscription(UUID.randomUUID().toString(),
                title.isEmpty() ? "Подписка" : title, source));
        });
    }

    private void subscriptionActions(ProfileStore.Subscription subscription) {
        new AlertDialog.Builder(this).setTitle(subscription.name())
            .setItems(new String[] { "Обновить", "Удалить" }, (dialog, choice) -> {
                if (choice == 0) refresh(subscription);
                else new AlertDialog.Builder(this).setTitle("Удалить подписку и её профили?")
                    .setMessage(subscription.name()).setNegativeButton("Отмена", null)
                    .setPositiveButton("Удалить", (confirm, which) -> {
                        try {
                            profiles.deleteSubscription(subscription.id());
                            render();
                        } catch (JSONException e) {
                            toast("Не удалось удалить подписку.");
                        }
                    }).show();
            }).show();
    }

    private void refresh(ProfileStore.Subscription subscription) {
        if (loadingSubscription) return;
        loadingSubscription = true;
        render();
        subscriptionWorker.execute(() -> {
            List<SubscriptionImport.Entry> entries = null;
            try {
                entries = SubscriptionImport.fetch(subscription.url());
            } catch (IOException | RuntimeException ignored) {
                // Preserve the saved subscription and cached profiles on a failed refresh.
            }
            List<SubscriptionImport.Entry> result = entries;
            runOnUiThread(() -> {
                if (isDestroyed() || isFinishing()) return;
                loadingSubscription = false;
                try {
                    if (result == null) toast("Не удалось загрузить совместимые профили.");
                    else {
                        profiles.updateSubscription(subscription, result);
                        toast("Загружено профилей: " + result.size());
                    }
                } catch (JSONException e) {
                    toast("Не удалось сохранить подписку.");
                }
                render();
            });
        });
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
