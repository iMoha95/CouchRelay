package app.couchrelay.tv;

import android.app.*;
import android.content.*;
import android.os.IBinder;
import android.security.keystore.*;
import android.util.Base64;
import java.security.KeyStore;
import javax.crypto.*;
import javax.crypto.spec.GCMParameterSpec;

public final class RelayService extends Service {
  static volatile Server server;
  static volatile String failure = "";

  SecretKey secret() throws Exception {
    KeyStore ks = KeyStore.getInstance("AndroidKeyStore");
    ks.load(null);
    if (ks.containsAlias("source")) return (SecretKey) ks.getKey("source", null);
    KeyGenerator gen = KeyGenerator.getInstance("AES", "AndroidKeyStore");
    gen.init(
        new KeyGenParameterSpec.Builder(
                "source", KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes("GCM")
            .setEncryptionPaddings("NoPadding")
            .build());
    return gen.generateKey();
  }

  void save(String url, String id) throws Exception {
    Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
    c.init(Cipher.ENCRYPT_MODE, secret());
    String encoded = Base64.encodeToString(c.doFinal(url.getBytes("UTF-8")), 2);
    Transfer.check(
        getSharedPreferences("source", 0)
            .edit()
            .putString("iv", Base64.encodeToString(c.getIV(), 2))
            .putString("url", encoded)
            .putString("id", id)
            .commit());
  }

  public void onCreate() {
    super.onCreate();
    NotificationManager nm = getSystemService(NotificationManager.class);
    nm.createNotificationChannel(new NotificationChannel("relay", "CouchRelay", 2));
    PendingIntent show =
        PendingIntent.getActivity(
            this, 0, new Intent(this, Main.class), PendingIntent.FLAG_IMMUTABLE);
    startForeground(
        11,
        new Notification.Builder(this, "relay")
            .setContentTitle("CouchRelay 4×")
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentText("Local TV playback")
            .setContentIntent(show)
            .build());
    try {
      SharedPreferences p = getSharedPreferences("source", 0);
      String base = "";
      if (p.contains("url")) {
        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(
            Cipher.DECRYPT_MODE,
            secret(),
            new GCMParameterSpec(128, Base64.decode(p.getString("iv", ""), 2)));
        base = new String(c.doFinal(Base64.decode(p.getString("url", ""), 2)), "UTF-8");
      }
      server = new Server(base, p.getString("id", ""), this::save);
      new Thread(server).start();
      failure = "";
    } catch (Exception e) {
      failure = "Start error: " + e.getClass().getSimpleName();
      stopSelf();
    }
  }

  public int onStartCommand(Intent i, int flags, int startId) {
    return START_NOT_STICKY;
  }

  public IBinder onBind(Intent i) {
    return null;
  }

  public void onDestroy() {
    if (server != null) server.stop();
    server = null;
    super.onDestroy();
  }
}
