package org.unperroflaco.moontransit;

import android.Manifest;
import android.app.Activity;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.os.Build;
import android.os.Handler;
import android.content.Context;
import android.content.pm.PackageManager;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Bundle;
import android.os.Looper;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.graphics.Color;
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
    private static final int PREDICTION_SECONDS = 180;
    private static final String CHANNEL_ID = "moontransit_alerts";
    private static final int NOTIFICATION_PERMISSION = 42;
    private static final long MONITOR_INTERVAL_MS = 30000L;
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private LocationManager locationManager;
    private TextView statusText, moonText, sunText, aircraftText, predictionText;
    private Button monitorButton;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private boolean monitoring = false;
    private String lastAlertKey = "";
    private long lastAlertTime = 0L;
    private double latitude = Double.NaN, longitude = Double.NaN, observerAltitudeM = 0.0;
    private boolean hasLocation = false;
    // Ventana solar: límite inferior fijo de -1° y límite superior configurable de +12° a +20°.
    private int solarMaxAltitude = 12;
    private TextView solarRangeText;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        locationManager = (LocationManager) getSystemService(Context.LOCATION_SERVICE);
        buildScreen();
        createNotificationChannel();
        requestLocation();
    }

    private void buildScreen() {
        ScrollView scroll = new ScrollView(this);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(20), dp(28), dp(20), dp(24));
        root.setBackgroundColor(Color.rgb(10, 17, 34));
        scroll.addView(root);

        root.addView(text("MOON TRANSIT", 27, true, Color.WHITE));
        root.addView(text("Detector de oportunidades fotográficas lunares", 14, false, Color.LTGRAY));
        addGap(root, 22);
        statusText = text("Buscando ubicación GPS…", 15, true, Color.rgb(135, 205, 255));
        root.addView(statusText);
        addGap(root, 14);
        moonText = text("🌙  Calculando posición de la Luna…", 17, true, Color.WHITE);
        root.addView(moonText);
        addGap(root, 10);
        sunText = text("☀️  Calculando posición del Sol…", 17, true, Color.rgb(255, 205, 110));
        root.addView(sunText);
        addGap(root, 10);
        root.addView(text("VENTANA DE BÚSQUEDA SOLAR", 15, true, Color.WHITE));
        solarRangeText = text("De −1° a +12°", 14, true, Color.rgb(255, 205, 110));
        root.addView(solarRangeText);
        SeekBar solarRange = new SeekBar(this);
        solarRange.setMax(8);
        solarRange.setProgress(0);
        root.addView(solarRange);
        root.addView(text("Desliza para ampliar el límite superior hasta +20°.", 12, false, Color.LTGRAY));
        solarRange.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar bar, int progress, boolean fromUser) {
                solarMaxAltitude = 12 + progress;
                solarRangeText.setText("De −1° a +" + solarMaxAltitude + "°");
                if (hasLocation) updateMoon();
            }
            @Override public void onStartTrackingTouch(SeekBar bar) { }
            @Override public void onStopTrackingTouch(SeekBar bar) { }
        });
        addGap(root, 18);
        Button gpsButton = button("ACTUALIZAR UBICACIÓN");
        root.addView(gpsButton);
        gpsButton.setOnClickListener(v -> requestLocation());
        Button aircraftButton = button("BUSCAR TRÁNSITOS LUNARES");
        root.addView(aircraftButton);
        aircraftButton.setOnClickListener(v -> loadAircraft());
        monitorButton = button("ACTIVAR VIGILANCIA AUTOMÁTICA");
        root.addView(monitorButton);
        monitorButton.setOnClickListener(v -> toggleMonitoring());
        addGap(root, 18);
        root.addView(text("POSIBLES TRÁNSITOS", 18, true, Color.WHITE));
        predictionText = text("Pulsa «Buscar tránsitos lunares» para analizar los aviones recibidos.", 14, false, Color.LTGRAY);
        root.addView(predictionText);
        addGap(root, 20);
        root.addView(text("TRÁFICO AÉREO ANALIZADO", 18, true, Color.WHITE));
        aircraftText = text("Todavía no se ha realizado ninguna consulta.", 14, false, Color.LTGRAY);
        root.addView(aircraftText);
        addGap(root, 22);
        root.addView(text("VERSIÓN 0.5.0 · LUNA + SOL\\n\\nBusca tránsitos aparentes de aviones frente a la Luna y frente al Sol. Ventana solar inicial: -1° a +12°, ampliable hasta +20°. Para fotografiar el Sol es imprescindible un filtro solar fotográfico adecuado delante del objetivo. Las predicciones son orientativas y dependen de la cobertura y latencia ADS-B.", 12, false, Color.rgb(170, 180, 198)));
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
        moonText.setText(String.format(Locale.getDefault(), "🌙  LUNA\nAzimut: %.1f°\nAltura sobre el horizonte: %.1f°\n%s", p[0], p[1], p[1] > 0 ? "Visible sobre el horizonte." : "Bajo el horizonte."));
        sunText.setText(String.format(Locale.getDefault(), "☀️  SOL\nAzimut: %.1f°\nAltura sobre el horizonte: %.1f°\n%s", sun[0], sun[1], sun[1] > -1.0 ? "En zona de horizonte/visible: búsqueda solar activa." : "Bajo el horizonte: sin búsqueda solar ahora."));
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
        if (monitoring) {
            monitoring = false; handler.removeCallbacks(monitorRunnable);
            monitorButton.setText("ACTIVAR VIGILANCIA AUTOMÁTICA");
            predictionText.setText("Vigilancia detenida."); return;
        }
        if (!hasLocation) { predictionText.setText("Primero actualiza tu ubicación GPS."); requestLocation(); return; }
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, NOTIFICATION_PERMISSION); return;
        }
        monitoring = true; monitorButton.setText("DETENER VIGILANCIA AUTOMÁTICA");
        predictionText.setText("Vigilancia activa: consulta cada 30 segundos mientras esta pantalla permanezca abierta.");
        loadAircraft(); handler.postDelayed(monitorRunnable, MONITOR_INTERVAL_MS);
    }
    private final Runnable monitorRunnable = new Runnable() {
        @Override public void run() { if (monitoring) { loadAircraft(); handler.postDelayed(this, MONITOR_INTERVAL_MS); } }
    };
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
        executor.execute(() -> {
            HttpURLConnection connection = null;
            try {
                String endpoint = String.format(Locale.US, "https://api.adsb.lol/v2/lat/%.4f/lon/%.4f/dist/250", obsLat, obsLon);
                connection = (HttpURLConnection)new URL(endpoint).openConnection();
                connection.setRequestMethod("GET"); connection.setConnectTimeout(12000); connection.setReadTimeout(12000);
                connection.setRequestProperty("User-Agent", "MoonTransit-Android/0.2");
                int code = connection.getResponseCode();
                if (code != 200) throw new Exception("HTTP " + code);
                java.io.InputStream in = connection.getInputStream();
                java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
                byte[] buffer = new byte[4096]; int n;
                while ((n = in.read(buffer)) != -1) out.write(buffer, 0, n);
                in.close();
                JSONObject json = new JSONObject(new String(out.toByteArray(), "UTF-8"));
                JSONArray aircraft = json.optJSONArray("aircraft");
                ArrayList<Candidate> candidates = new ArrayList<Candidate>();
                int count = aircraft == null ? 0 : aircraft.length();
                Date now = new Date();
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
                    double planeAltM = altitudeFt * 0.3048;
                    double currentSep = angularSeparation(moonNow, apparentDirection(obsLat, obsLon, obsAlt, planeLat, planeLon, planeAltM));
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
                    candidates.add(new Candidate("LUNA · " + callsign, altitudeFt, speedKt, track, currentSep, bestSep, bestSeconds));
                    if (bestSunSep < Double.POSITIVE_INFINITY) candidates.add(new Candidate("SOL · " + callsign, altitudeFt, speedKt, track, currentSunSep, bestSunSep, bestSunSeconds));
                }
                Collections.sort(candidates, new Comparator<Candidate>() {
                    @Override public int compare(Candidate x, Candidate y) { return Double.compare(x.bestSep, y.bestSep); }
                });
                StringBuilder predictions = new StringBuilder();
                predictions.append("Aviones con posición y velocidad válidas: ").append(candidates.size()).append("\n");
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
                traffic.append("Aeronaves recibidas: ").append(count).append("\nCon datos utilizables: ").append(candidates.size()).append("\nFuente: adsb.lol\n\n");
                for (int i=0; i<Math.min(candidates.size(), 12); i++) {
                    Candidate c = candidates.get(i);
                    traffic.append(c.callsign).append(" · separación mínima ").append(String.format(Locale.US, "%.2f°", c.bestSep)).append("\n");
                }
                final String pMessage = predictions.toString(), tMessage = traffic.toString();
                runOnUiThread(() -> { predictionText.setText(pMessage); aircraftText.setText(tMessage); });
            } catch (Exception e) {
                final String message = "No se pudieron consultar los vuelos: " + e.getMessage() + "\nComprueba tu conexión e inténtalo de nuevo.";
                runOnUiThread(() -> { predictionText.setText(message); aircraftText.setText(message); });
            } finally { if (connection != null) connection.disconnect(); }
        });
    }

    private static class Candidate {
        String callsign; double altitudeFt, speedKt, track, currentSep, bestSep; int seconds;
        Candidate(String c, double a, double s, double t, double now, double best, int sec) {
            callsign=c; altitudeFt=a; speedKt=s; track=t; currentSep=now; bestSep=best; seconds=sec;
        }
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

    private double angularSeparation(double[] moon, double[] plane) {
        double az1=Math.toRadians(moon[0]), el1=Math.toRadians(moon[1]);
        double az2=Math.toRadians(plane[0]), el2=Math.toRadians(plane[1]);
        double dot=Math.sin(el1)*Math.sin(el2)+Math.cos(el1)*Math.cos(el2)*Math.cos(az1-az2);
        dot=Math.max(-1.0,Math.min(1.0,dot));
        return Math.toDegrees(Math.acos(dot));
    }

    @Override protected void onPause() { super.onPause(); if (monitoring) { monitoring=false; handler.removeCallbacks(monitorRunnable); if (monitorButton != null) monitorButton.setText("ACTIVAR VIGILANCIA AUTOMÁTICA"); } }
    @Override protected void onDestroy() { handler.removeCallbacksAndMessages(null); super.onDestroy(); executor.shutdownNow(); }
}
