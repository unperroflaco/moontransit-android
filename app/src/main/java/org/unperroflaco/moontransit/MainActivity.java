package org.unperroflaco.moontransit;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.os.Build;
import android.os.Handler;
import androidx.work.Constraints;
import androidx.work.ExistingPeriodicWorkPolicy;
import androidx.work.NetworkType;
import androidx.work.PeriodicWorkRequest;
import androidx.work.OneTimeWorkRequest;
import androidx.work.WorkManager;
import java.util.concurrent.TimeUnit;
import android.content.Context;
import android.content.pm.PackageManager;
import android.location.Location;
import android.hardware.GeomagneticField;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Bundle;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.widget.Switch;
import android.os.Looper;
import android.view.View;
import android.view.MotionEvent;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.graphics.Color;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.util.TypedValue;
import org.json.JSONArray;
import org.json.JSONObject;
import java.net.HttpURLConnection;
import java.net.URL;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends Activity {
    private static final int LOCATION_PERMISSION = 41;
    private static final double EARTH_KM = 6371.0;
    private static final double MOON_LIMIT_DEG = 0.30;
    private static final double RADAR_NEAR_LIMIT_KM = 100.0;
    private static final int PREDICTION_SECONDS = 180;
    private static final String CHANNEL_ID = "moontransit_alerts";
    private static final int NOTIFICATION_PERMISSION = 42;
    private static final String MONITOR_WORK = "moontransit_aircraft_monitor";
    private static final String PREFS = "moontransit_settings";
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private LocationManager locationManager;
    private TextView statusText, aircraftText, predictionText;
    private RadarView radarView;
    private Button monitorButton;
    private Switch compassSwitch;
    private SensorManager sensorManager;
    private Sensor rotationSensor;
    private boolean compassEnabled = false;
    private float compassHeading = 0f;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private boolean monitoring = false;
    private String lastAlertKey = "";
    private long lastAlertTime = 0L;
    private double latitude = Double.NaN, longitude = Double.NaN, observerAltitudeM = 0.0;
    private boolean hasLocation = false;
    // Ventana solar: límite inferior fijo de -1° y límite superior configurable de +12° a +20°.
    private int solarMaxAltitude = 12;
    private TextView solarRangeText;
    private TextView distanceRangeText;
    private int searchRadiusKm = 50;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        locationManager = (LocationManager) getSystemService(Context.LOCATION_SERVICE);
        sensorManager = (SensorManager) getSystemService(Context.SENSOR_SERVICE);
        rotationSensor = sensorManager.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR);
        buildScreen();
        monitoring = getSharedPreferences(PREFS, MODE_PRIVATE).getBoolean("monitoring", false);
        if (monitoring && monitorButton != null) monitorButton.setText("DETENER VIGILANCIA AUTOMÁTICA");
        createNotificationChannel();
        requestLocation();
    }

    private void buildScreen() {
        ScrollView scroll = new ScrollView(this);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(20), dp(18), dp(20), dp(24));
        root.setBackgroundColor(Color.rgb(10, 17, 34));
        scroll.addView(root);

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(android.view.Gravity.CENTER_VERTICAL);
        TextView appTitle = text("MOON TRANSIT", 25, true, Color.WHITE);
        header.addView(appTitle, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        TextView menuButton = text("☰", 30, true, Color.WHITE);
        menuButton.setGravity(android.view.Gravity.CENTER);
        menuButton.setContentDescription("Abrir menú de ajustes");
        menuButton.setBackgroundColor(Color.TRANSPARENT);
        menuButton.setPadding(dp(12), dp(4), dp(4), dp(4));
        menuButton.setClickable(true);
        menuButton.setFocusable(true);
        header.addView(menuButton, new LinearLayout.LayoutParams(dp(52), dp(48)));
        root.addView(header);
        root.addView(text("Detector de tránsitos frente a la Luna y el Sol", 13, false, Color.LTGRAY));

        LinearLayout menuPanel = new LinearLayout(this);
        menuPanel.setOrientation(LinearLayout.VERTICAL);
        menuPanel.setPadding(dp(14), dp(12), dp(14), dp(12));
        menuPanel.setBackgroundColor(Color.rgb(20, 34, 55));
        menuPanel.setVisibility(View.GONE);
        LinearLayout.LayoutParams menuParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        menuParams.topMargin = dp(8);
        root.addView(menuPanel, menuParams);
        menuButton.setOnClickListener(v -> {
            boolean open = menuPanel.getVisibility() != View.VISIBLE;
            menuPanel.setVisibility(open ? View.VISIBLE : View.GONE);
            menuButton.setText(open ? "×" : "☰");
            menuButton.setContentDescription(open ? "Cerrar menú" : "Abrir menú de ajustes");
        });

        statusText = text("Buscando ubicación GPS…", 15, true, Color.rgb(135, 205, 255));
        root.addView(statusText);
        addGap(root, 12);
        root.addView(text("RADAR CELESTE Y DE AVIONES", 18, true, Color.WHITE));
        root.addView(text("Tu posición está en el centro. Los anillos representan alturas sobre el horizonte.", 12, false, Color.LTGRAY));
        compassSwitch = new Switch(this);
        compassSwitch.setText("BRÚJULA: orientar radar con el móvil");
        compassSwitch.setTextColor(Color.WHITE);
        compassSwitch.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        compassSwitch.setPadding(0, dp(8), 0, dp(8));
        if (rotationSensor == null) {
            compassSwitch.setEnabled(false);
            compassSwitch.setText("BRÚJULA no disponible en este dispositivo");
        }
        root.addView(compassSwitch);
        compassSwitch.setOnCheckedChangeListener((buttonView, checked) -> {
            compassEnabled = checked;
            if (radarView != null) radarView.setCompass(checked, compassHeading);
            if (checked && rotationSensor != null) startCompass();
            else stopCompass();
        });
        radarView = new RadarView(this);
        root.addView(radarView, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(360)));

        addGap(menuPanel, 4);
        menuPanel.addView(text("AJUSTES DE BÚSQUEDA", 17, true, Color.WHITE));
        addGap(menuPanel, 8);
        menuPanel.addView(text("VENTANA DE BÚSQUEDA SOLAR", 15, true, Color.WHITE));
        solarRangeText = text("De −1° a +12°", 14, true, Color.rgb(255, 205, 110));
        menuPanel.addView(solarRangeText);
        SeekBar solarRange = new SeekBar(this);
        solarRange.setMax(8);
        solarRange.setProgress(solarMaxAltitude - 12);
        menuPanel.addView(solarRange);
        menuPanel.addView(text("Desliza para ampliar el límite superior hasta +20°.", 12, false, Color.LTGRAY));
        solarRange.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar bar, int progress, boolean fromUser) {
                solarMaxAltitude = 12 + progress;
                solarRangeText.setText("De −1° a +" + solarMaxAltitude + "°");
                if (hasLocation) updateMoon();
            }
            @Override public void onStartTrackingTouch(SeekBar bar) { }
            @Override public void onStopTrackingTouch(SeekBar bar) { }
        });

        addGap(menuPanel, 12);
        menuPanel.addView(text("DISTANCIA DE BÚSQUEDA", 15, true, Color.WHITE));
        searchRadiusKm = getSharedPreferences(PREFS, MODE_PRIVATE).getInt("searchRadiusKm", 50);
        distanceRangeText = text("Radio: " + searchRadiusKm + " km", 14, true, Color.rgb(135, 205, 255));
        menuPanel.addView(distanceRangeText);
        SeekBar distanceRange = new SeekBar(this);
        distanceRange.setMax(95);
        distanceRange.setProgress(searchRadiusKm - 5);
        menuPanel.addView(distanceRange);
        menuPanel.addView(text("Desliza para ajustar el radio entre 5 y 100 kilómetros.", 12, false, Color.LTGRAY));
        distanceRange.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar bar, int progress, boolean fromUser) {
                searchRadiusKm = 5 + progress;
                distanceRangeText.setText("Radio: " + searchRadiusKm + " km");
                if (fromUser) getSharedPreferences(PREFS, MODE_PRIVATE).edit().putInt("searchRadiusKm", searchRadiusKm).apply();
            }
            @Override public void onStartTrackingTouch(SeekBar bar) { }
            @Override public void onStopTrackingTouch(SeekBar bar) { }
        });

        addGap(menuPanel, 14);
        menuPanel.addView(text("ACCIONES", 17, true, Color.WHITE));
        Button gpsButton = button("ACTUALIZAR UBICACIÓN");
        menuPanel.addView(gpsButton);
        gpsButton.setOnClickListener(v -> { menuPanel.setVisibility(View.GONE); menuButton.setText("☰"); requestLocation(); });
        Button aircraftButton = button("BUSCAR TRÁNSITOS");
        menuPanel.addView(aircraftButton);
        aircraftButton.setOnClickListener(v -> { menuPanel.setVisibility(View.GONE); menuButton.setText("☰"); loadAircraft(); });
        monitorButton = button("ACTIVAR VIGILANCIA AUTOMÁTICA");
        menuPanel.addView(monitorButton);
        monitorButton.setOnClickListener(v -> { menuPanel.setVisibility(View.GONE); menuButton.setText("☰"); toggleMonitoring(); });
        Button closeButton = button("CERRAR APLICACIÓN");
        menuPanel.addView(closeButton);
        closeButton.setOnClickListener(v -> { menuPanel.setVisibility(View.GONE); menuButton.setText("☰"); closeApplication(); });

        addGap(menuPanel, 14);
        menuPanel.addView(text("INFORMACIÓN", 17, true, Color.WHITE));
        menuPanel.addView(text("VERSIÓN 0.10.4 · VIGILANCIA AUTOMÁTICA\n\nBusca tránsitos aparentes de aviones frente a la Luna y frente al Sol. Ventana solar inicial: -1° a +12°, ampliable hasta +20°. Para fotografiar el Sol es imprescindible un filtro solar fotográfico adecuado delante del objetivo. Las predicciones son orientativas y dependen de la cobertura y latencia ADS-B.", 12, false, Color.rgb(170, 180, 198)));

        addGap(root, 18);
        root.addView(text("POSIBLES TRÁNSITOS", 18, true, Color.WHITE));
        predictionText = text("Pulsa «Buscar tránsitos» desde el menú para analizar los aviones recibidos.", 14, false, Color.LTGRAY);
        root.addView(predictionText);
        addGap(root, 20);
        root.addView(text("TRÁFICO AÉREO ANALIZADO", 18, true, Color.WHITE));
        aircraftText = text("Todavía no se ha realizado ninguna consulta.", 14, false, Color.LTGRAY);
        root.addView(aircraftText);
        setContentView(scroll);
    }

    private TextView text(String value, int size, boolean bold, int color) {
        TextView t = new TextView(this);
        t.setText(value); t.setTextColor(color); t.setTextSize(TypedValue.COMPLEX_UNIT_SP, size);
        if (bold) t.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        t.setPadding(0, dp(5), 0, dp(5));
        return t;
    }
    private Button button(String value) {
        Button b = new Button(this); b.setText(value); b.setTextColor(Color.WHITE);
        b.setBackgroundTintList(android.content.res.ColorStateList.valueOf(Color.rgb(35, 100, 170)));
        return b;
    }
    private void addGap(LinearLayout l, int h) { View v = new View(this); l.addView(v, new LinearLayout.LayoutParams(1, dp(h))); }
    private int dp(int n) { return (int)(n * getResources().getDisplayMetrics().density + 0.5f); }

    private void requestLocation() {
        if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED &&
            checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION}, LOCATION_PERMISSION);
            return;
        }
        statusText.setText("Obteniendo coordenadas GPS…");
        try {
            Location best = null;
            for (String provider : locationManager.getProviders(true)) {
                Location candidate = locationManager.getLastKnownLocation(provider);
                if (candidate != null && (best == null || candidate.getTime() > best.getTime())) best = candidate;
            }
            if (best != null) updateLocation(best);
            LocationListener listener = new LocationListener() {
                @Override public void onLocationChanged(Location location) { updateLocation(location); locationManager.removeUpdates(this); }
                @Override public void onProviderEnabled(String provider) { }
                @Override public void onProviderDisabled(String provider) { }
            };
            String provider = checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
                    ? LocationManager.GPS_PROVIDER : LocationManager.NETWORK_PROVIDER;
            locationManager.requestSingleUpdate(provider, listener, Looper.getMainLooper());
        } catch (Exception e) { statusText.setText("No se pudo obtener GPS. Comprueba que la ubicación está activada."); }
    }

    private void updateLocation(Location location) {
        latitude = location.getLatitude(); longitude = location.getLongitude();
        observerAltitudeM = location.hasAltitude() ? location.getAltitude() : 0.0;
        getSharedPreferences(PREFS, MODE_PRIVATE).edit().putString("latitude", String.valueOf(latitude)).putString("longitude", String.valueOf(longitude)).putString("altitude", String.valueOf(observerAltitudeM)).apply();
        hasLocation = true;
        statusText.setText(String.format(Locale.getDefault(), "GPS: %.5f, %.5f", latitude, longitude));
        updateMoon();
    }

    @Override public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(requestCode, permissions, results);
        if (requestCode == LOCATION_PERMISSION && results.length > 0 && results[0] == PackageManager.PERMISSION_GRANTED) requestLocation();
        else if (requestCode == LOCATION_PERMISSION) statusText.setText("Permiso de ubicación denegado.");
        else if (requestCode == NOTIFICATION_PERMISSION) {
            if (results.length > 0 && results[0] == PackageManager.PERMISSION_GRANTED) toggleMonitoring();
            else predictionText.setText("Sin permiso de notificaciones. Puedes seguir haciendo búsquedas manuales.");
        }
    }

    private void updateMoon() {
        if (!hasLocation) return;
        double[] p = moonPosition(new Date(), latitude, longitude);
        double[] sun = sunPosition(new Date(), latitude, longitude);
        if (radarView != null) radarView.setCelestial(p, sun);

    }

    // Approximate geocentric lunar orbit converted to local azimuth and altitude.
    private double[] moonPosition(Date date, double lat, double lon) {
        double jd = date.getTime() / 86400000.0 + 2440587.5;
        double d = jd - 2451543.5;
        double N = norm(125.1228 - 0.0529538083*d);
        double i = 5.1454, w = norm(318.0634 + 0.1643573223*d), a = 60.2666, e = 0.054900;
        double M = norm(115.3654 + 13.0649929509*d);
        double E = M + e * 180.0/Math.PI * Math.sin(Math.toRadians(M)) * (1 + e*Math.cos(Math.toRadians(M)));
        double xv = a * (Math.cos(Math.toRadians(E)) - e);
        double yv = a * Math.sqrt(1-e*e) * Math.sin(Math.toRadians(E));
        double v = Math.toDegrees(Math.atan2(yv, xv)), r = Math.sqrt(xv*xv + yv*yv);
        double xh = r*(Math.cos(Math.toRadians(N))*Math.cos(Math.toRadians(v+w)) - Math.sin(Math.toRadians(N))*Math.sin(Math.toRadians(v+w))*Math.cos(Math.toRadians(i)));
        double yh = r*(Math.sin(Math.toRadians(N))*Math.cos(Math.toRadians(v+w)) + Math.cos(Math.toRadians(N))*Math.sin(Math.toRadians(v+w))*Math.cos(Math.toRadians(i)));
        double zh = r*Math.sin(Math.toRadians(v+w))*Math.sin(Math.toRadians(i));
        double eps = Math.toRadians(23.4393 - 3.563E-7*d);
        double xe = xh, ye = yh*Math.cos(eps) - zh*Math.sin(eps), ze = yh*Math.sin(eps) + zh*Math.cos(eps);
        double T = (jd - 2451545.0)/36525.0;
        double gmst = norm(280.46061837 + 360.98564736629*(jd-2451545.0) + 0.000387933*T*T - T*T*T/38710000.0);
        // Topocentric correction: subtract the observer's geocentric position from the Moon vector.
        double sidereal = Math.toRadians(norm(gmst + lon));
        double phiObs = Math.toRadians(lat);
        double obsX = Math.cos(phiObs)*Math.cos(sidereal);
        double obsY = Math.cos(phiObs)*Math.sin(sidereal);
        double obsZ = Math.sin(phiObs);
        xe -= obsX; ye -= obsY; ze -= obsZ;
        double ra = Math.atan2(ye, xe), dec = Math.atan2(ze, Math.sqrt(xe*xe+ye*ye));
        double ha = Math.toRadians(norm(gmst + lon - Math.toDegrees(ra)));
        if (ha > Math.PI) ha -= 2*Math.PI;
        double phi = Math.toRadians(lat);
        double alt = Math.asin(Math.sin(phi)*Math.sin(dec) + Math.cos(phi)*Math.cos(dec)*Math.cos(ha));
        double az = Math.atan2(-Math.sin(ha)*Math.cos(dec), Math.sin(dec)*Math.cos(phi)-Math.cos(dec)*Math.sin(phi)*Math.cos(ha));
        return new double[]{norm(Math.toDegrees(az)), Math.toDegrees(alt)};
    }

    // Approximate apparent solar coordinates using a compact NOAA-style model.
    private double[] sunPosition(Date date, double lat, double lon) {
        double jd = date.getTime() / 86400000.0 + 2440587.5;
        double T = (jd - 2451545.0) / 36525.0;
        double L0 = norm(280.46646 + T*(36000.76983 + 0.0003032*T));
        double M = 357.52911 + T*(35999.05029 - 0.0001537*T);
        double C = Math.sin(Math.toRadians(M))*(1.914602 - T*(0.004817 + 0.000014*T)) + Math.sin(Math.toRadians(2*M))*(0.019993 - 0.000101*T) + Math.sin(Math.toRadians(3*M))*0.000289;
        double omega = 125.04 - 1934.136*T;
        double lambda = L0 + C - 0.00569 - 0.00478*Math.sin(Math.toRadians(omega));
        double epsilon0 = 23.0 + (26.0 + (21.448 - T*(46.815 + T*(0.00059 - T*0.001813)))/60.0)/60.0;
        double epsilon = epsilon0 + 0.00256*Math.cos(Math.toRadians(omega));
        double ra = Math.atan2(Math.cos(Math.toRadians(epsilon))*Math.sin(Math.toRadians(lambda)), Math.cos(Math.toRadians(lambda)));
        double dec = Math.asin(Math.sin(Math.toRadians(epsilon))*Math.sin(Math.toRadians(lambda)));
        double gmst = norm(280.46061837 + 360.98564736629*(jd-2451545.0) + 0.000387933*T*T - T*T*T/38710000.0);
        double ha = Math.toRadians(norm(gmst + lon - Math.toDegrees(ra)));
        if (ha > Math.PI) ha -= 2*Math.PI;
        double phi = Math.toRadians(lat);
        double alt = Math.asin(Math.sin(phi)*Math.sin(dec) + Math.cos(phi)*Math.cos(dec)*Math.cos(ha));
        double az = Math.atan2(-Math.sin(ha)*Math.cos(dec), Math.sin(dec)*Math.cos(phi)-Math.cos(dec)*Math.sin(phi)*Math.cos(ha));
        return new double[]{norm(Math.toDegrees(az)), Math.toDegrees(alt)};
    }

    private void toggleMonitoring() {
        boolean active = getSharedPreferences(PREFS, MODE_PRIVATE).getBoolean("monitoring", false);
        if (active) {
            WorkManager.getInstance(this).cancelUniqueWork(MONITOR_WORK);
            getSharedPreferences(PREFS, MODE_PRIVATE).edit().putBoolean("monitoring", false).apply();
            monitoring = false;
            monitorButton.setText("ACTIVAR VIGILANCIA AUTOMÁTICA");
            predictionText.setText("Vigilancia automática detenida.");
            return;
        }
        if (!hasLocation) { predictionText.setText("Primero actualiza tu ubicación GPS."); requestLocation(); return; }
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, NOTIFICATION_PERMISSION); return;
        }
        final String[] intervals = new String[]{"15 minutos", "30 minutos", "1 hora", "2 horas", "6 horas"};
        final long[] minutes = new long[]{15, 30, 60, 120, 360};
        new AlertDialog.Builder(this).setTitle("Frecuencia de vigilancia")
            .setItems(intervals, (dialog, which) -> {
                long selected = minutes[which];
                getSharedPreferences(PREFS, MODE_PRIVATE).edit().putInt("solarLimit", solarMaxAltitude).putBoolean("monitoring", true).apply();
                Constraints constraints = new Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build();
                PeriodicWorkRequest request = new PeriodicWorkRequest.Builder(AircraftMonitorWorker.class, selected, TimeUnit.MINUTES)
                    .setConstraints(constraints).addTag(MONITOR_WORK).build();
                WorkManager.getInstance(this).enqueueUniquePeriodicWork(MONITOR_WORK, ExistingPeriodicWorkPolicy.REPLACE, request);
                WorkManager.getInstance(this).enqueue(new OneTimeWorkRequest.Builder(AircraftMonitorWorker.class)
                    .setConstraints(constraints).addTag(MONITOR_WORK).build());
                monitoring = true;
                monitorButton.setText("DETENER VIGILANCIA AUTOMÁTICA");
                predictionText.setText("Vigilancia activa cada " + intervals[which] + ". Android realizará las consultas aunque la pantalla esté apagada. El intervalo real puede retrasarse por el ahorro de batería.");
                loadAircraft();
            }).setNegativeButton("Cancelar", null).show();
    }

    private void closeApplication() {
        new AlertDialog.Builder(this)
            .setTitle("Cerrar MoonTransit")
            .setMessage("Se detendrá también la vigilancia automática y no se realizarán más consultas en segundo plano.")
            .setNegativeButton("Cancelar", null)
            .setPositiveButton("Cerrar", (dialog, which) -> {
                getSharedPreferences(PREFS, MODE_PRIVATE).edit().putBoolean("monitoring", false).apply();
                WorkManager.getInstance(this).cancelUniqueWork(MONITOR_WORK);
                WorkManager.getInstance(this).cancelAllWorkByTag(MONITOR_WORK);
                monitoring = false;
                finishAffinity();
            })
            .show();
    }

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel channel = new NotificationChannel(CHANNEL_ID, "Avisos de tránsito lunar", NotificationManager.IMPORTANCE_HIGH);
            channel.setDescription("Posibles cruces de aviones frente a la Luna.");
            ((NotificationManager)getSystemService(Context.NOTIFICATION_SERVICE)).createNotificationChannel(channel);
        }
    }
    private void notifyTransit(Candidate c) {
        long now = System.currentTimeMillis();
        if (c.callsign.equals(lastAlertKey) && now-lastAlertTime < 180000L) return;
        lastAlertKey = c.callsign; lastAlertTime = now;
        Notification.Builder b = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(this, CHANNEL_ID) : new Notification.Builder(this);
        b.setSmallIcon(android.R.drawable.ic_dialog_info).setContentTitle("Posible tránsito: " + c.callsign)
         .setContentText("Cruce estimado en " + c.seconds + " segundos. ¡Prepara la cámara!").setAutoCancel(true);
        ((NotificationManager)getSystemService(Context.NOTIFICATION_SERVICE)).notify(7301,b.build());
    }
    private void loadAircraft() {
        if (!hasLocation) { predictionText.setText("Primero necesitamos obtener tu ubicación GPS."); return; }
        predictionText.setText("Consultando aviones y calculando posibles cruces…");
        aircraftText.setText("Esperando datos ADS-B…");
        final double obsLat = latitude, obsLon = longitude, obsAlt = observerAltitudeM;
        final int solarLimit = solarMaxAltitude;
        final int radiusKm = searchRadiusKm;
        final int radiusNm = (int)Math.ceil(radiusKm / 1.852);
        executor.execute(() -> {
            HttpURLConnection connection = null;
            try {
                String endpoint = String.format(Locale.US, "https://api.adsb.lol/v2/point/%.4f/%.4f/%d", obsLat, obsLon, radiusNm);
                connection = (HttpURLConnection)new URL(endpoint).openConnection();
                connection.setRequestMethod("GET"); connection.setConnectTimeout(12000); connection.setReadTimeout(12000);
                connection.setRequestProperty("User-Agent", "MoonTransit-Android/0.10.4");
                int code = connection.getResponseCode();
                if (code != 200) throw new Exception("HTTP " + code);
                java.io.InputStream in = connection.getInputStream();
                java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
                byte[] buffer = new byte[4096]; int n;
                while ((n = in.read(buffer)) != -1) out.write(buffer, 0, n);
                in.close();
                JSONObject json = new JSONObject(new String(out.toByteArray(), "UTF-8"));
                JSONArray aircraft = json.optJSONArray("ac");
                if (aircraft == null) aircraft = json.optJSONArray("aircraft");
                String apiMessage = json.optString("msg", "sin mensaje");
                int apiTotal = json.optInt("total", aircraft == null ? 0 : aircraft.length());
                long apiDataTime = json.optLong("now", 0L);
                ArrayList<Candidate> candidates = new ArrayList<Candidate>();
                final ArrayList<RadarTarget> radarTargets = new ArrayList<RadarTarget>();
                int count = aircraft == null ? 0 : aircraft.length();
                int validAircraftCount = 0;
                Date now = new Date();
                final String queryTimestamp = new SimpleDateFormat("dd/MM/yyyy HH:mm:ss", Locale.getDefault()).format(now);
                double[] moonNow = moonPosition(now, obsLat, obsLon);
                double[] sunNow = sunPosition(now, obsLat, obsLon);
                boolean solarWindow = sunNow[1] >= -1.0 && sunNow[1] <= solarLimit;
                for (int i=0; aircraft != null && i<count; i++) {
                    JSONObject a = aircraft.optJSONObject(i);
                    if (a == null || !a.has("lat") || !a.has("lon")) continue;
                    double planeLat = a.optDouble("lat", Double.NaN), planeLon = a.optDouble("lon", Double.NaN);
                    double altitudeFt = altitudeFeet(a.opt("alt_baro"));
                    double speedKt = a.optDouble("gs", Double.NaN), track = a.optDouble("track", Double.NaN);
                    if (!finite(planeLat) || !finite(planeLon) || !finite(altitudeFt) || !finite(speedKt) || !finite(track)) continue;
                    double horizontalDistanceKm = haversineKm(obsLat, obsLon, planeLat, planeLon);
                    if (horizontalDistanceKm > radiusKm) continue;
                    validAircraftCount++;
                    double planeAltM = altitudeFt * 0.3048;
                    double[] planeDirection = apparentDirection(obsLat, obsLon, obsAlt, planeLat, planeLon, planeAltM);
                    double altitudeDifferenceKm = (planeAltM - obsAlt) / 1000.0;
                    double surfaceChordKm = 2.0 * EARTH_KM * Math.sin(horizontalDistanceKm / (2.0 * EARTH_KM));
                    double directDistanceKm = Math.sqrt(surfaceChordKm * surfaceChordKm + altitudeDifferenceKm * altitudeDifferenceKm);
                    double currentSep = angularSeparation(moonNow, planeDirection);
                    double bestSep = currentSep; int bestSeconds = 0;
                    double currentSunSep = solarWindow ? angularSeparation(sunNow, apparentDirection(obsLat, obsLon, obsAlt, planeLat, planeLon, planeAltM)) : Double.POSITIVE_INFINITY;
                    double bestSunSep = currentSunSep; int bestSunSeconds = 0;
                    double speedMps = speedKt * 0.514444;
                    for (int seconds=5; seconds<=PREDICTION_SECONDS; seconds+=5) {
                        double[] future = destination(planeLat, planeLon, track, speedMps * seconds / 1000.0);
                        Date futureTime = new Date(now.getTime() + seconds*1000L);
                        double[] moonFuture = moonPosition(futureTime, obsLat, obsLon);
                        double sep = angularSeparation(moonFuture, apparentDirection(obsLat, obsLon, obsAlt, future[0], future[1], planeAltM));
                        if (sep < bestSep) { bestSep = sep; bestSeconds = seconds; }
                        double[] sunFuture = sunPosition(futureTime, obsLat, obsLon);
                        if (sunFuture[1] >= -1.0 && sunFuture[1] <= solarLimit) {
                            double sunSep = angularSeparation(sunFuture, apparentDirection(obsLat, obsLon, obsAlt, future[0], future[1], planeAltM));
                            if (sunSep < bestSunSep) { bestSunSep = sunSep; bestSunSeconds = seconds; }
                        }
                    }
                    String callsign = a.optString("flight", "").trim();
                    if (callsign.length()==0) callsign = a.optString("hex", "Aeronave");
                    String aircraftType = a.optString("t", "").trim();
                    if (aircraftType.length() == 0) aircraftType = a.optString("desc", "No disponible").trim();
                    if (aircraftType.length() == 0) aircraftType = "No disponible";
                    String registration = a.optString("r", "").trim();
                    if (registration.length() == 0) registration = "No disponible";
                    String aircraftSize = aircraftSizeLabel(a.optString("category", ""));
                    boolean transitCandidate = bestSep <= MOON_LIMIT_DEG || bestSunSep <= MOON_LIMIT_DEG;
                    radarTargets.add(new RadarTarget(callsign, aircraftType, registration, aircraftSize,
                            planeDirection[0], planeDirection[1], horizontalDistanceKm, directDistanceKm,
                            altitudeFt, speedKt, track, Math.min(bestSep, bestSunSep), transitCandidate));
                    candidates.add(new Candidate("LUNA · " + callsign, altitudeFt, speedKt, track, currentSep, bestSep, bestSeconds));
                    if (bestSunSep < Double.POSITIVE_INFINITY) candidates.add(new Candidate("SOL · " + callsign, altitudeFt, speedKt, track, currentSunSep, bestSunSep, bestSunSeconds));
                }
                Collections.sort(candidates, new Comparator<Candidate>() {
                    @Override public int compare(Candidate x, Candidate y) { return Double.compare(x.bestSep, y.bestSep); }
                });
                StringBuilder predictions = new StringBuilder();
                predictions.append("Consulta realizada: ").append(queryTimestamp).append("\n");
                predictions.append("Radio de búsqueda: ").append(radiusKm).append(" km\n");
                predictions.append("Aviones con posición y velocidad válidas dentro del radio: ").append(validAircraftCount).append("\n");
                predictions.append("Ventana: próximos 3 minutos · umbral: ").append(String.format(Locale.US, "%.2f°", MOON_LIMIT_DEG)).append("\n\n");
                int shown = 0;
                for (Candidate c : candidates) {
                    if (c.bestSep <= MOON_LIMIT_DEG) {
                        boolean solar = c.callsign.startsWith("SOL · ");
                        if (monitoring && c.seconds > 0 && c.seconds <= 60) notifyTransit(c);
                        predictions.append(solar ? "☀️ " : "🌙 ").append(c.callsign).append("\n");
                        predictions.append(c.seconds == 0 ? "Ya está dentro del umbral estimado" : "Posible cruce en unos " + c.seconds + " s").append("\n");
                        predictions.append(String.format(Locale.getDefault(), "Separación mínima: %.3f° · ahora: %.2f°\nAltitud: %.0f ft · velocidad: %.0f kt · rumbo: %.0f°\n\n",
                                c.bestSep, c.currentSep, c.altitudeFt, c.speedKt, c.track));
                        shown++;
                    }
                }
                if (shown == 0) predictions.append("No se ha encontrado ningún posible cruce lunar ni solar en los próximos 3 minutos. Ventana solar configurada: -1° a +" + solarLimit + "°. Para fotografiar el Sol es imprescindible un filtro solar fotográfico adecuado delante del objetivo.");
                StringBuilder traffic = new StringBuilder();
                traffic.append("Consulta realizada: ").append(queryTimestamp).append("\nServidor ADS-B: ").append(apiMessage).append("\nTotal indicado por servidor: ").append(apiTotal).append("\nAeronaves recibidas: ").append(count).append("\nCon datos utilizables: ").append(validAircraftCount).append("\n");
                if (apiDataTime > 0) traffic.append("Datos del servidor (UTC): ").append(new SimpleDateFormat("dd/MM/yyyy HH:mm:ss", Locale.US).format(new Date(apiDataTime))).append("\n");
                traffic.append("Radio configurado: ").append(radiusKm).append(" km · fuente: adsb.lol\n\n");
                final String pMessage = predictions.toString(), tMessage = traffic.toString();
                runOnUiThread(() -> {
                    predictionText.setText(pMessage);
                    aircraftText.setText(tMessage);
                    if (radarView != null) radarView.setAircraft(radarTargets);
                });
            } catch (Exception e) {
                final String message = "No se pudieron consultar los vuelos: " + e.getMessage() + "\nComprueba tu conexión e inténtalo de nuevo.";
                runOnUiThread(() -> { predictionText.setText(message); aircraftText.setText(message); });
            } finally { if (connection != null) connection.disconnect(); }
        });
    }

    private static class RadarTarget {
        final String callsign, aircraftType, registration, aircraftSize;
        final double azimuth, altitude, horizontalKm, directKm, altitudeFt, speedKt, track, bestSeparation;
        final boolean candidate;
        RadarTarget(String name, String type, String reg, String size, double az, double alt,
                    double horizontal, double direct, double feet, double speed, double heading,
                    double separation, boolean isCandidate) {
            callsign=name; aircraftType=type; registration=reg; aircraftSize=size;
            azimuth=az; altitude=alt; horizontalKm=horizontal; directKm=direct;
            altitudeFt=feet; speedKt=speed; track=heading; bestSeparation=separation; candidate=isCandidate;
        }
    }

    private class RadarView extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final ArrayList<RadarTarget> targets = new ArrayList<RadarTarget>();
        private double[] moon, sun;
        private boolean compassMode = false;
        private float heading = 0f;
        private final int grid = Color.rgb(42, 69, 91);
        RadarView(Context context) { super(context); setClickable(true); }
        void setCelestial(double[] m, double[] s) { moon = m; sun = s; invalidate(); }
        void setCompass(boolean enabled, float azimuth) { compassMode = enabled; heading = azimuth; invalidate(); }
        void setHeading(float azimuth) { heading = azimuth; invalidate(); }
        void setAircraft(ArrayList<RadarTarget> list) {
            targets.clear();
            if (list != null) targets.addAll(list);
            invalidate();
        }
        private void line(Canvas c, float x1, float y1, float x2, float y2, int color) {
            paint.setColor(color); paint.setStrokeWidth(dp(1)); paint.setStyle(Paint.Style.STROKE);
            c.drawLine(x1, y1, x2, y2, paint);
        }
        private void label(Canvas c, String value, float x, float y, int color, float size, Paint.Align align) {
            paint.setStyle(Paint.Style.FILL); paint.setColor(color); paint.setTextSize(size);
            paint.setTypeface(Typeface.DEFAULT_BOLD); paint.setTextAlign(align); c.drawText(value, x, y, paint);
        }
        private void marker(Canvas c, double az, double alt, String symbol, int color, float size, float cx, float cy, float maxR) {
            if (alt < 0 || alt > 90) return;
            double angle = Math.toRadians(az);
            float r = maxR * (float)(90.0 - alt) / 90.0f;
            float x = cx + (float)Math.sin(angle) * r, y = cy - (float)Math.cos(angle) * r;
            paint.setStyle(Paint.Style.FILL); paint.setColor(color); c.drawCircle(x, y, size, paint);
            label(c, symbol, x + dp(8), y - dp(7), color, dp(11), Paint.Align.LEFT);
        }
        private void drawAircraft(Canvas c, float x, float y, float track, int color) {
            // Silueta compacta vista desde arriba: nariz hacia el norte cuando track = 0°.
            // Dimensiones aproximadas: 18 dp de largo por 14 dp de envergadura.
            float u = dp(1);
            android.graphics.Path plane = new android.graphics.Path();
            plane.moveTo(0, -9 * u);
            plane.lineTo(1.5f * u, -5 * u);
            plane.lineTo(7 * u, -1.5f * u);
            plane.lineTo(6.2f * u, 1.2f * u);
            plane.lineTo(1.7f * u, 0.1f * u);
            plane.lineTo(1.7f * u, 6 * u);
            plane.lineTo(4 * u, 7.5f * u);
            plane.lineTo(4 * u, 9 * u);
            plane.lineTo(0, 8 * u);
            plane.lineTo(-4 * u, 9 * u);
            plane.lineTo(-4 * u, 7.5f * u);
            plane.lineTo(-1.7f * u, 6 * u);
            plane.lineTo(-1.7f * u, 0.1f * u);
            plane.lineTo(-6.2f * u, 1.2f * u);
            plane.lineTo(-7 * u, -1.5f * u);
            plane.lineTo(-1.5f * u, -5 * u);
            plane.close();

            int save = c.save();
            c.translate(x, y);
            c.rotate(track);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(color);
            c.drawPath(plane, paint);
            // Contorno oscuro fino para que el símbolo siga siendo legible sobre la retícula.
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(dp(1));
            paint.setStrokeJoin(Paint.Join.ROUND);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setColor(Color.rgb(5, 14, 28));
            c.drawPath(plane, paint);
            paint.setStyle(Paint.Style.FILL);
            c.restoreToCount(save);
        }
        @Override protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            float w = getWidth(), h = getHeight();
            canvas.drawColor(Color.rgb(5, 14, 28));
            int canvasSave = canvas.save();
            if (compassMode) canvas.rotate(-heading, w / 2f, h / 2f + dp(3));
            float cx = w / 2f, cy = h / 2f + dp(3);
            float radius = Math.min(w * 0.40f, h * 0.38f);
            paint.setStyle(Paint.Style.STROKE); paint.setStrokeWidth(dp(1)); paint.setColor(grid);
            canvas.drawCircle(cx, cy, radius, paint);
            for (int elevation = 15; elevation <= 75; elevation += 15) {
                float rr = radius * (90 - elevation) / 90f;
                paint.setColor(elevation == 15 ? Color.rgb(48, 86, 108) : grid);
                paint.setStyle(Paint.Style.STROKE);
                canvas.drawCircle(cx, cy, rr, paint);
                label(canvas, elevation + "°", cx + dp(6), cy - rr + dp(12), Color.rgb(115, 155, 181), dp(10), Paint.Align.LEFT);
            }
            line(canvas, cx-radius, cy, cx+radius, cy, grid);
            line(canvas, cx, cy-radius, cx, cy+radius, grid);
            line(canvas, cx-radius*.71f, cy-radius*.71f, cx+radius*.71f, cy+radius*.71f, Color.rgb(29,49,68));
            line(canvas, cx+radius*.71f, cy-radius*.71f, cx-radius*.71f, cy+radius*.71f, Color.rgb(29,49,68));
            label(canvas, "N", cx, cy-radius-dp(8), Color.rgb(126,190,218), dp(16), Paint.Align.CENTER);
            label(canvas, "S", cx, cy+radius+dp(4), Color.rgb(126,190,218), dp(16), Paint.Align.CENTER);
            label(canvas, "E", cx+radius+dp(9), cy+dp(5), Color.rgb(126,190,218), dp(16), Paint.Align.LEFT);
            label(canvas, "W", cx-radius-dp(9), cy+dp(5), Color.rgb(126,190,218), dp(16), Paint.Align.RIGHT);
            paint.setStyle(Paint.Style.FILL); paint.setColor(Color.rgb(31,205,166)); canvas.drawCircle(cx,cy,dp(8),paint);
            paint.setStyle(Paint.Style.STROKE); paint.setStrokeWidth(dp(2)); canvas.drawCircle(cx,cy,dp(14),paint);
            if (moon != null) marker(canvas, moon[0], moon[1], "L", Color.rgb(174,211,240), dp(7), cx,cy,radius);
            if (sun != null) marker(canvas, sun[0], sun[1], "S", Color.rgb(255,190,48), dp(8), cx,cy,radius);
            int visible = 0;
            for (RadarTarget target : targets) {
                if (target.altitude < 0 || target.altitude > 90) continue;
                double angle = Math.toRadians(target.azimuth);
                float rr = radius * (float)(90.0-target.altitude)/90.0f;
                float x = cx+(float)Math.sin(angle)*rr, y = cy-(float)Math.cos(angle)*rr;
                int targetColor;
                if (target.candidate) targetColor = Color.rgb(45, 220, 115);
                else if (target.horizontalKm > RADAR_NEAR_LIMIT_KM) targetColor = Color.rgb(245, 75, 75);
                else targetColor = Color.rgb(255, 205, 55);
                drawAircraft(canvas, x, y, (float)target.track, targetColor);
                visible++;
            }
            canvas.restoreToCount(canvasSave);
            label(canvas, visible + " aviones sobre el horizonte", dp(10), h-dp(22), Color.rgb(145,174,194), dp(10), Paint.Align.LEFT);
            label(canvas, "VERDE candidato · AMARILLO <100 km · ROJO >100 km", dp(10), h-dp(7), Color.rgb(145,174,194), dp(9), Paint.Align.LEFT);
        }
        @Override public boolean onTouchEvent(MotionEvent event) {
            if (event.getAction() == MotionEvent.ACTION_UP) {
                float w=getWidth(), h=getHeight(), cx=w/2f, cy=h/2f+dp(3);
                float radius=Math.min(w*0.40f,h*0.38f);
                RadarTarget nearest=null; double nearestPx=Double.MAX_VALUE;
                for (RadarTarget target : targets) {
                    if (target.altitude < 0 || target.altitude > 90) continue;
                    double angle=Math.toRadians(target.azimuth - (compassMode ? heading : 0f));
                    float rr=radius*(float)(90.0-target.altitude)/90.0f;
                    float x=cx+(float)Math.sin(angle)*rr, y=cy-(float)Math.cos(angle)*rr;
                    double d=Math.hypot(event.getX()-x,event.getY()-y);
                    if (d < dp(24) && d < nearestPx) { nearest=target; nearestPx=d; }
                }
                if (nearest != null) {
                    String sizeText = "No se puede determinar";
                    if ("GRANDE".equals(nearest.aircraftSize)) sizeText = "Sí";
                    else if ("PEQUEÑO".equals(nearest.aircraftSize)) sizeText = "No";
                    String message =
                            "Tipo de avión: " + nearest.aircraftType + "\n" +
                            "Matrícula: " + nearest.registration + "\n" +
                            "¿Avión grande?: " + sizeText + "\n" +
                            "Distancia directa: " + String.format(Locale.getDefault(),"%.1f km",nearest.directKm) + "\n" +
                            "Altura: " + String.format(Locale.getDefault(),"%.0f m",nearest.altitudeFt * 0.3048) + "\n" +
                            "Velocidad: " + String.format(Locale.getDefault(),"%.0f km/h",nearest.speedKt * 1.852) + "\n" +
                            "Mejor aproximación prevista a Sol/Luna: " + String.format(Locale.getDefault(),"%.3f°",nearest.bestSeparation);
                    new AlertDialog.Builder(getContext()).setTitle("Datos del avión").setMessage(message).setPositiveButton("Cerrar",null).show();
                    performClick();
                }
                return true;
            }
            return true;
        }
    }

    private final SensorEventListener compassListener = new SensorEventListener() {
        private final float[] rotationMatrix = new float[9];
        private final float[] orientation = new float[3];
        @Override public void onSensorChanged(SensorEvent event) {
            if (!compassEnabled || event.sensor.getType() != Sensor.TYPE_ROTATION_VECTOR) return;
            SensorManager.getRotationMatrixFromVector(rotationMatrix, event.values);
            SensorManager.getOrientation(rotationMatrix, orientation);
            float newHeading = (float)Math.toDegrees(orientation[0]);
            if (hasLocation) {
                GeomagneticField field = new GeomagneticField((float)latitude, (float)longitude,
                        (float)observerAltitudeM, System.currentTimeMillis());
                newHeading += field.getDeclination();
            }
            newHeading = (newHeading % 360f + 360f) % 360f;
            float delta = ((newHeading - compassHeading + 540f) % 360f) - 180f;
            compassHeading = (compassHeading + delta * 0.22f + 360f) % 360f;
            if (radarView != null) radarView.setHeading(compassHeading);
        }
        @Override public void onAccuracyChanged(Sensor sensor, int accuracy) { }
    };

    private void startCompass() {
        if (sensorManager != null && rotationSensor != null)
            sensorManager.registerListener(compassListener, rotationSensor, SensorManager.SENSOR_DELAY_GAME);
    }
    private void stopCompass() {
        if (sensorManager != null) sensorManager.unregisterListener(compassListener);
    }
    @Override protected void onResume() {
        super.onResume();
        if (compassEnabled) startCompass();
    }

    private static class Candidate {
        String callsign; double altitudeFt, speedKt, track, currentSep, bestSep; int seconds;
        Candidate(String c, double a, double s, double t, double now, double best, int sec) {
            callsign=c; altitudeFt=a; speedKt=s; track=t; currentSep=now; bestSep=best; seconds=sec;
        }
    }

    private String aircraftSizeLabel(String category) {
        if (category == null) return "NO DETERMINADO";
        String code = category.trim().toUpperCase(Locale.US);
        if ("A3".equals(code) || "A4".equals(code) || "A5".equals(code)) return "GRANDE";
        if ("A1".equals(code) || "A2".equals(code)) return "PEQUEÑO";
        return "NO DETERMINADO";
    }

    private double altitudeFeet(Object value) {
        if (value == null || value == JSONObject.NULL) return Double.NaN;
        if (value instanceof Number) return ((Number)value).doubleValue();
        try { return Double.parseDouble(String.valueOf(value)); } catch (Exception e) { return Double.NaN; }
    }
    private boolean finite(double v) { return !Double.isNaN(v) && !Double.isInfinite(v); }
    private double norm(double x) { x = x % 360.0; return x < 0 ? x+360.0 : x; }

    // Great-circle forward projection from current ADS-B track and ground speed.
    private double[] destination(double lat, double lon, double bearingDeg, double distanceKm) {
        double p1=Math.toRadians(lat), l1=Math.toRadians(lon), b=Math.toRadians(bearingDeg), d=distanceKm/EARTH_KM;
        double p2=Math.asin(Math.sin(p1)*Math.cos(d)+Math.cos(p1)*Math.sin(d)*Math.cos(b));
        double l2=l1+Math.atan2(Math.sin(b)*Math.sin(d)*Math.cos(p1), Math.cos(d)-Math.sin(p1)*Math.sin(p2));
        return new double[]{Math.toDegrees(p2), Math.toDegrees(l2)};
    }

    // Convert aircraft geodetic position to observer-local east/north/up angles.
    private double[] apparentDirection(double obsLat, double obsLon, double obsAltM,
                                       double targetLat, double targetLon, double targetAltM) {
        double p=Math.toRadians(obsLat), l=Math.toRadians(obsLon);
        double p2=Math.toRadians(targetLat), l2=Math.toRadians(targetLon);
        double r1=EARTH_KM+obsAltM/1000.0, r2=EARTH_KM+targetAltM/1000.0;
        double ox=r1*Math.cos(p)*Math.cos(l), oy=r1*Math.cos(p)*Math.sin(l), oz=r1*Math.sin(p);
        double tx=r2*Math.cos(p2)*Math.cos(l2), ty=r2*Math.cos(p2)*Math.sin(l2), tz=r2*Math.sin(p2);
        double dx=tx-ox, dy=ty-oy, dz=tz-oz;
        double east=-Math.sin(l)*dx+Math.cos(l)*dy;
        double north=-Math.sin(p)*Math.cos(l)*dx-Math.sin(p)*Math.sin(l)*dy+Math.cos(p)*dz;
        double up=Math.cos(p)*Math.cos(l)*dx+Math.cos(p)*Math.sin(l)*dy+Math.sin(p)*dz;
        double az=norm(Math.toDegrees(Math.atan2(east,north)));
        double alt=Math.toDegrees(Math.atan2(up,Math.sqrt(east*east+north*north)));
        return new double[]{az,alt};
    }

    private double haversineKm(double lat1, double lon1, double lat2, double lon2) {
        double p1=Math.toRadians(lat1), p2=Math.toRadians(lat2);
        double dp=p2-p1, dl=Math.toRadians(lon2-lon1);
        double a=Math.sin(dp/2.0)*Math.sin(dp/2.0)+Math.cos(p1)*Math.cos(p2)*Math.sin(dl/2.0)*Math.sin(dl/2.0);
        return 2.0*EARTH_KM*Math.atan2(Math.sqrt(a),Math.sqrt(Math.max(0.0,1.0-a)));
    }

    private double angularSeparation(double[] moon, double[] plane) {
        double az1=Math.toRadians(moon[0]), el1=Math.toRadians(moon[1]);
        double az2=Math.toRadians(plane[0]), el2=Math.toRadians(plane[1]);
        double dot=Math.sin(el1)*Math.sin(el2)+Math.cos(el1)*Math.cos(el2)*Math.cos(az1-az2);
        dot=Math.max(-1.0,Math.min(1.0,dot));
        return Math.toDegrees(Math.acos(dot));
    }

    @Override protected void onPause() { stopCompass(); super.onPause(); }
    @Override protected void onDestroy() { handler.removeCallbacksAndMessages(null); super.onDestroy(); executor.shutdownNow(); }
}
