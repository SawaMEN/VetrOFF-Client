package app.vetroff.client.standalone;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkRequest;
import android.net.VpnService;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelFileDescriptor;

import com.vetroff.androidtun.Androidtun;
import com.vetroff.androidtun.Session;

import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

public final class TunnelService extends VpnService {
    enum Status { IDLE, STARTING, READY, STOPPING, FAILED }

    static final String STATE_CHANGED = "app.vetroff.client.standalone.STATE_CHANGED";
    static final String STOP = "app.vetroff.client.standalone.STOP";
    static final String PROFILE = "profile";
    static volatile Status status = Status.IDLE;

    private static final String CHANNEL = "tunnel";
    private static final int NOTIFICATION_ID = 1;
    private static final int MTU = 1500;
    private static final String DNS4 = "9.9.9.9";
    private static final String DNS6 = "2620:fe::fe";

    private final Handler main = new Handler(Looper.getMainLooper());
    private final ScheduledThreadPoolExecutor worker = new ScheduledThreadPoolExecutor(1);
    private ParcelFileDescriptor tun;
    private Session session;
    private SocksTunnel socks;
    private volatile boolean closing;
    private ConnectivityManager connectivity;

    private final ConnectivityManager.NetworkCallback networks = new ConnectivityManager.NetworkCallback() {
        @Override public void onAvailable(Network network) { networkChanged(); }
        @Override public void onLost(Network network) { networkChanged(); }
    };

    @Override public void onCreate() {
        super.onCreate();
        worker.setExecuteExistingDelayedTasksAfterShutdownPolicy(false);
        worker.setContinueExistingPeriodicTasksAfterShutdownPolicy(false);
        NotificationManager notifications = getSystemService(NotificationManager.class);
        notifications.createNotificationChannel(new NotificationChannel(CHANNEL, "VPN", NotificationManager.IMPORTANCE_LOW));
        connectivity = getSystemService(ConnectivityManager.class);
        connectivity.registerNetworkCallback(new NetworkRequest.Builder()
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
            .build(), networks, main);
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        if (closing) return START_NOT_STICKY;
        if (intent == null || STOP.equals(intent.getAction())) {
            stopTunnel(Status.IDLE);
            return START_NOT_STICKY;
        }
        if (status == Status.STARTING || status == Status.READY) return START_NOT_STICKY;
        ProfileStore.Profile profile = new ProfileStore(this).get(intent.getStringExtra(PROFILE));
        setStatus(Status.STARTING);
        startForeground(NOTIFICATION_ID, notification("Запуск туннеля…"));
        worker.execute(() -> startTunnel(profile));
        return START_NOT_STICKY;
    }

    private void startTunnel(ProfileStore.Profile profile) {
        try {
            if (profile == null || !profile.protocol().accepts(profile.link()) || prepare(this) != null) {
                throw new IllegalStateException("Profile or VPN permission unavailable");
            }
            Protocol protocol = profile.protocol();
            Builder builder = new Builder().setSession("VetrOFF").setMtu(MTU).setBlocking(false)
                .addAddress("198.18.0.1", 30).addAddress("fd00:1822::1", 64)
                .addRoute("0.0.0.0", 0).addRoute("::", 0)
                .addDisallowedApplication(getPackageName());
            for (String bypass : new ProfileStore(this).bypassPackages()) {
                try {
                    builder.addDisallowedApplication(bypass);
                } catch (PackageManager.NameNotFoundException ignored) {
                    // The exclusion can outlive an app that has been uninstalled.
                }
            }
            if (protocol == Protocol.NAIVE) builder.addDnsServer(SocksTunnel.NAIVE_DNS);
            else builder.addDnsServer(DNS4).addDnsServer(DNS6);
            tun = builder.establish();
            if (tun == null || closing) throw new IllegalStateException("VPN interface unavailable");
            if (protocol == Protocol.VETROFF) {
                session = Androidtun.start(profile.link(), tun.getFd(), MTU, DNS4, DNS6, false);
            } else {
                socks = SocksTunnel.start(this, profile, tun.getFd(), MTU, () -> closing);
            }
            if (!closing) {
                worker.scheduleWithFixedDelay(this::checkSession, 1, 1, TimeUnit.SECONDS);
                main.post(() -> {
                    if (closing) return;
                    setStatus(Status.READY);
                    getSystemService(NotificationManager.class).notify(NOTIFICATION_ID, notification("VPN-интерфейс запущен"));
                });
            }
        } catch (Exception | LinkageError e) {
            main.post(() -> stopTunnel(Status.FAILED));
        }
    }

    private void checkSession() {
        if (closing) return;
        if ((session != null && !session.running()) || (socks != null && !socks.running())) {
            main.post(() -> stopTunnel(Status.FAILED));
        }
    }

    private void networkChanged() {
        if (closing) return;
        worker.execute(() -> {
            try {
                if (!closing && session != null && session.running()) session.notifyNetworkChange();
            } catch (Exception e) {
                main.post(() -> stopTunnel(Status.FAILED));
            }
        });
    }

    private void stopTunnel(Status finalStatus) {
        if (closing) return;
        closing = true;
        setStatus(Status.STOPPING);
        worker.execute(() -> {
            closeTunnel();
            main.post(() -> {
                setStatus(finalStatus);
                stopForeground(STOP_FOREGROUND_REMOVE);
                stopSelf();
            });
        });
        worker.shutdown();
    }

    private void closeTunnel() {
        try {
            if (session != null) session.stop();
            if (socks != null) socks.close();
        } catch (Exception ignored) {
            // Closing the Android descriptor still tears down the system interface.
        } finally {
            session = null;
            socks = null;
            if (tun != null) {
                try { tun.close(); } catch (java.io.IOException ignored) {}
                tun = null;
            }
        }
    }

    @Override public void onRevoke() {
        main.post(() -> stopTunnel(Status.IDLE));
    }

    @Override public void onDestroy() {
        connectivity.unregisterNetworkCallback(networks);
        if (!closing) {
            closing = true;
            worker.execute(this::closeTunnel);
            worker.shutdown();
            setStatus(Status.IDLE);
        }
        super.onDestroy();
    }

    private void setStatus(Status value) {
        status = value;
        TunnelLog.add(switch (value) {
            case IDLE -> "Туннель закрыт";
            case STARTING -> "Запуск VPN";
            case READY -> "Локальный TUN запущен";
            case STOPPING -> "Закрытие VPN";
            case FAILED -> "Ошибка запуска или остановка ядра";
        });
        sendBroadcast(new Intent(STATE_CHANGED).setPackage(getPackageName()));
    }

    private Notification notification(String message) {
        int immutable = PendingIntent.FLAG_IMMUTABLE;
        PendingIntent open = PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class), immutable);
        PendingIntent stop = PendingIntent.getService(this, 1,
            new Intent(this, TunnelService.class).setAction(STOP), immutable);
        return new Notification.Builder(this, CHANNEL).setContentTitle("VetrOFF").setContentText(message)
            .setSmallIcon(android.R.drawable.ic_lock_lock).setOngoing(true).setContentIntent(open)
            .addAction(new Notification.Action.Builder(null, "Отключить", stop).build()).build();
    }
}
