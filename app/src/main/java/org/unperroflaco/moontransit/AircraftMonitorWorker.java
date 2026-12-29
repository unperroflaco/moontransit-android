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
        if (!prefs.getBoolean("monitoring", false) || isStopped()) return Result.success();
        String lat = prefs.getString("latitude", null);
        String lon = prefs.getString("longitude", null);
        if (lat == null || lon == null) {
            showNotification(context, "No se pudo consultar", "Falta la ubicación GPS. Abre MoonTransit y actualiza tu ubicación.");
            return Result.retry();
        }

        int radiusKm = prefs.getInt("searchRadiusKm", 50);
        int radiusNm = (int)Math.ceil(radiusKm / 1.852);
        HttpURLConnection connection = null;
        try {
            if (!prefs.getBoolean("monitoring", false) || isStopped()) return Result.success();
            String endpoint = String.format(Locale.US, "https://api.adsb.lol/v2/point/%s/%s/%d", lat, lon, radiusNm);
            connection = (HttpURLConnection) new URL(endpoint).openConnection();
            connection.setRequestMethod("GET");
            connection.setConnectTimeout(15000);
            connection.setReadTimeout(15000);
            connection.setRequestProperty("User-Agent", "MoonTransit-Android/0.10.4");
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
                if (a == null || !a.has("lat") || !a.has("lon") || !a.has("gs") || !a.has("track")) continue;
                double aircraftLat = a.optDouble("lat", Double.NaN);
                double aircraftLon = a.optDouble("lon", Double.NaN);
                if (Double.isNaN(aircraftLat) || Double.isNaN(aircraftLon)) continue;
                if (distanceKm(Double.parseDouble(lat), Double.parseDouble(lon), aircraftLat, aircraftLon) <= radiusKm) positioned++;
            }
            String stamp = new SimpleDateFormat("dd/MM/yyyy HH:mm:ss", Locale.getDefault()).format(new Date());
            String message = positioned == 0
                ? "Consulta " + stamp + ": no hay aviones utilizables dentro de " + radiusKm + " km (recibidos: " + received + ")."
                : "Consulta " + stamp + ": " + positioned + " aviones dentro de " + radiusKm + " km (recibidos: " + received + ").";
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

    private double distanceKm(double lat1, double lon1, double lat2, double lon2) {
        double earthKm = 6371.0;
        double p1 = Math.toRadians(lat1), p2 = Math.toRadians(lat2);
        double dp = p2 - p1, dl = Math.toRadians(lon2 - lon1);
        double a = Math.sin(dp / 2.0) * Math.sin(dp / 2.0)
                + Math.cos(p1) * Math.cos(p2) * Math.sin(dl / 2.0) * Math.sin(dl / 2.0);
        return 2.0 * earthKm * Math.atan2(Math.sqrt(a), Math.sqrt(Math.max(0.0, 1.0 - a)));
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
