package org.unperroflaco.moontransit;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.Context;
import android.os.Build;

import androidx.annotation.NonNull;
import androidx.work.Worker;
import androidx.work.WorkerParameters;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

public class AircraftMonitorWorker extends Worker {
    private static final String PREFS = "moontransit_settings";
    private static final String CHANNEL_ID = "moontransit_alerts";

    public AircraftMonitorWorker(@NonNull Context context, @NonNull WorkerParameters params) {
        super(context, params);
    }

    @NonNull
    @Override
    public Result doWork() {
        Context context = getApplicationContext();
        android.content.SharedPreferences prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        String lat = prefs.getString("latitude", null);
        String lon = prefs.getString("longitude", null);
        if (lat == null || lon == null) {
            showNotification(context, "No se pudo consultar", "Falta la ubicación GPS. Abre MoonTransit y actualiza tu ubicación.");
            return Result.retry();
        }

        HttpURLConnection connection = null;
        try {
            String endpoint = String.format(Locale.US, "https://api.adsb.lol/v2/point/%s/%s/250", lat, lon);
            connection = (HttpURLConnection) new URL(endpoint).openConnection();
            connection.setRequestMethod("GET");
            connection.setConnectTimeout(15000);
            connection.setReadTimeout(15000);
            connection.setRequestProperty("User-Agent", "MoonTransit-Android/0.9.0");
            int code = connection.getResponseCode();
            if (code != 200) throw new Exception("HTTP " + code);
            InputStream in = connection.getInputStream();
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[4096];
            int n;
            while ((n = in.read(buffer)) != -1) out.write(buffer, 0, n);
            in.close();
            JSONObject json = new JSONObject(new String(out.toByteArray(), "UTF-8"));
            JSONArray aircraft = json.optJSONArray("ac");
            if (aircraft == null) aircraft = json.optJSONArray("aircraft");
            int received = aircraft == null ? 0 : aircraft.length();
            int positioned = 0;
            for (int i = 0; aircraft != null && i < aircraft.length(); i++) {
                JSONObject a = aircraft.optJSONObject(i);
                if (a == null) continue;
                if (a.has("lat") && a.has("lon") && a.has("gs") && a.has("track")) positioned++;
            }
            String stamp = new SimpleDateFormat("dd/MM/yyyy HH:mm:ss", Locale.getDefault()).format(new Date());
            String message = positioned == 0
                ? "Consulta " + stamp + ": no se han recibido aviones con datos de posición y velocidad."
                : "Consulta " + stamp + ": " + positioned + " aviones con posición y velocidad (recibidos: " + received + ").";
            showNotification(context, positioned == 0 ? "MoonTransit: sin aviones" : "MoonTransit: aviones detectados", message);
            return Result.success();
        } catch (Exception e) {
            String stamp = new SimpleDateFormat("dd/MM/yyyy HH:mm:ss", Locale.getDefault()).format(new Date());
            showNotification(context, "MoonTransit: error de consulta", stamp + " · " + e.getMessage());
            return Result.retry();
        } finally {
            if (connection != null) connection.disconnect();
        }
    }

    private void showNotification(Context context, String title, String message) {
        NotificationManager manager = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel channel = new NotificationChannel(CHANNEL_ID, "Avisos de tránsito lunar", NotificationManager.IMPORTANCE_DEFAULT);
            channel.setDescription("Resultado de las consultas automáticas de tráfico aéreo.");
            manager.createNotificationChannel(channel);
        }
        Notification.Builder builder = Build.VERSION.SDK_INT >= 26
            ? new Notification.Builder(context, CHANNEL_ID)
            : new Notification.Builder(context);
        builder.setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(title)
            .setContentText(message)
            .setStyle(new Notification.BigTextStyle().bigText(message))
            .setAutoCancel(true);
        manager.notify((int) (System.currentTimeMillis() & 0x7fffffff), builder.build());
    }
}
