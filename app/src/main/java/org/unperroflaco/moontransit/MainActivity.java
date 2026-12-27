package org.unperroflaco.moontransit;

import android.Manifest;
import android.app.Activity;
import android.content.Context;
import android.content.pm.PackageManager;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Bundle;
import android.os.Build;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.graphics.Color;
import android.graphics.Typeface;
import android.util.TypedValue;
import org.json.JSONArray;
import org.json.JSONObject;
import java.net.HttpURLConnection;
import java.net.URL;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends Activity {
    private static final int LOCATION_PERMISSION = 41;
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private LocationManager locationManager;
    private TextView statusText, moonText, aircraftText;
    private double latitude = Double.NaN, longitude = Double.NaN;
    private boolean hasLocation = false;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        locationManager = (LocationManager) getSystemService(Context.LOCATION_SERVICE);
        buildScreen();
        requestLocation();
    }

    private void buildScreen() {
        ScrollView scroll = new ScrollView(this);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(20), dp(28), dp(20), dp(24));
        root.setBackgroundColor(Color.rgb(10, 17, 34));
        scroll.addView(root);

        TextView title = text("MOON TRANSIT", 27, true, Color.WHITE);
        root.addView(title);
        TextView subtitle = text("Radar de oportunidades fotográficas lunares", 14, false, Color.LTGRAY);
        root.addView(subtitle);
        addGap(root, 22);

        statusText = text("Buscando ubicación GPS…", 15, true, Color.rgb(135, 205, 255));
        root.addView(statusText);
        addGap(root, 14);
        moonText = text("🌙  Calculando posición de la Luna…", 17, true, Color.WHITE);
        root.addView(moonText);
        addGap(root, 20);

        Button gpsButton = button("ACTUALIZAR UBICACIÓN");
        root.addView(gpsButton);
        gpsButton.setOnClickListener(v -> requestLocation());
        Button aircraftButton = button("CONSULTAR AVIONES CERCANOS");
        root.addView(aircraftButton);
        aircraftButton.setOnClickListener(v -> loadAircraft());
        addGap(root, 18);

        TextView heading = text("TRÁFICO AÉREO", 18, true, Color.WHITE);
        root.addView(heading);
        aircraftText = text("Pulsa «Consultar aviones cercanos» para obtener datos ADS-B.", 14, false, Color.LTGRAY);
        root.addView(aircraftText);
        addGap(root, 22);
        TextView note = text("VERSIÓN 0.1.0 · PROTOTIPO\n\nEsta versión muestra la posición aproximada de la Luna y aviones detectados por ADS-B. Todavía no predice cruces lunares ni envía avisos en segundo plano. La distancia cercana no significa que un avión vaya a pasar por delante de la Luna.", 12, false, Color.rgb(170, 180, 198));
        root.addView(note);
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
            if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED) {
                locationManager.requestSingleUpdate(LocationManager.GPS_PROVIDER, listener, Looper.getMainLooper());
            } else {
                locationManager.requestSingleUpdate(LocationManager.NETWORK_PROVIDER, listener, Looper.getMainLooper());
            }
        } catch (Exception e) { statusText.setText("No se pudo obtener GPS. Comprueba que la ubicación está activada."); }
    }

    private void updateLocation(Location location) {
        latitude = location.getLatitude(); longitude = location.getLongitude(); hasLocation = true;
        statusText.setText(String.format(Locale.getDefault(), "GPS: %.5f, %.5f", latitude, longitude));
        updateMoon();
    }

    @Override public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(requestCode, permissions, results);
        if (requestCode == LOCATION_PERMISSION && results.length > 0 && results[0] == PackageManager.PERMISSION_GRANTED) requestLocation();
        else if (requestCode == LOCATION_PERMISSION) statusText.setText("Permiso de ubicación denegado.");
    }

    private void updateMoon() {
        if (!hasLocation) return;
        double[] p = moonPosition(new Date(), latitude, longitude);
        moonText.setText(String.format(Locale.getDefault(), "🌙  LUNA\nAzimut: %.1f°\nAltura sobre el horizonte: %.1f°\n\nLos valores son aproximados y sirven como primera referencia.", p[0], p[1]));
    }

    // Low-precision lunar position: sufficient for the initial display, not for transit prediction.
    private double[] moonPosition(Date date, double lat, double lon) {
        double jd = date.getTime() / 86400000.0 + 2440587.5;
        double d = jd - 2451543.5;
        double N = norm(125.1228 - 0.0529538083*d);
        double i = 5.1454;
        double w = norm(318.0634 + 0.1643573223*d);
        double a = 60.2666;
        double e = 0.054900;
        double M = norm(115.3654 + 13.0649929509*d);
        double E = M + e * 180.0/Math.PI * Math.sin(Math.toRadians(M)) * (1 + e*Math.cos(Math.toRadians(M)));
        double xv = a * (Math.cos(Math.toRadians(E)) - e);
        double yv = a * Math.sqrt(1-e*e) * Math.sin(Math.toRadians(E));
        double v = Math.toDegrees(Math.atan2(yv, xv));
        double r = Math.sqrt(xv*xv + yv*yv);
        double xh = r*(Math.cos(Math.toRadians(N))*Math.cos(Math.toRadians(v+w)) - Math.sin(Math.toRadians(N))*Math.sin(Math.toRadians(v+w))*Math.cos(Math.toRadians(i)));
        double yh = r*(Math.sin(Math.toRadians(N))*Math.cos(Math.toRadians(v+w)) + Math.cos(Math.toRadians(N))*Math.sin(Math.toRadians(v+w))*Math.cos(Math.toRadians(i)));
        double zh = r*Math.sin(Math.toRadians(v+w))*Math.sin(Math.toRadians(i));
        double eps = Math.toRadians(23.4393 - 3.563E-7*d);
        double xe = xh;
        double ye = yh*Math.cos(eps) - zh*Math.sin(eps);
        double ze = yh*Math.sin(eps) + zh*Math.cos(eps);
        double ra = Math.atan2(ye, xe);
        double dec = Math.atan2(ze, Math.sqrt(xe*xe+ye*ye));
        double T = (jd - 2451545.0)/36525.0;
        double gmst = norm(280.46061837 + 360.98564736629*(jd-2451545.0) + 0.000387933*T*T - T*T*T/38710000.0);
        double ha = Math.toRadians(norm(gmst + lon - Math.toDegrees(ra)));
        if (ha > Math.PI) ha -= 2*Math.PI;
        double phi = Math.toRadians(lat);
        double alt = Math.asin(Math.sin(phi)*Math.sin(dec) + Math.cos(phi)*Math.cos(dec)*Math.cos(ha));
        double az = Math.atan2(-Math.sin(ha)*Math.cos(dec), Math.sin(dec)*Math.cos(phi)-Math.cos(dec)*Math.sin(phi)*Math.cos(ha));
        return new double[]{norm(Math.toDegrees(az)), Math.toDegrees(alt)};
    }
    private double norm(double x) { x = x % 360.0; return x < 0 ? x+360.0 : x; }

    private void loadAircraft() {
        if (!hasLocation) { aircraftText.setText("Primero necesitamos obtener tu ubicación GPS."); return; }
        aircraftText.setText("Consultando datos ADS-B gratuitos…");
        executor.execute(() -> {
            HttpURLConnection connection = null;
            try {
                String endpoint = String.format(Locale.US, "https://api.adsb.lol/v2/lat/%.4f/lon/%.4f/dist/250", latitude, longitude);
                connection = (HttpURLConnection)new URL(endpoint).openConnection();
                connection.setRequestMethod("GET"); connection.setConnectTimeout(12000); connection.setReadTimeout(12000);
                connection.setRequestProperty("User-Agent", "MoonTransit-Android/0.1");
                int code = connection.getResponseCode();
                if (code != 200) throw new Exception("HTTP " + code);
                java.io.InputStream in = connection.getInputStream();
                java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
                byte[] buffer = new byte[4096]; int n;
                while ((n = in.read(buffer)) != -1) out.write(buffer, 0, n);
                in.close();
                JSONObject json = new JSONObject(new String(out.toByteArray(), "UTF-8"));
                JSONArray aircraft = json.optJSONArray("aircraft");
                StringBuilder result = new StringBuilder();
                int count = aircraft == null ? 0 : aircraft.length();
                result.append("Aeronaves recibidas: ").append(count).append("\nRadio consultado: 250 km\nFuente: adsb.lol\n\n");
                for (int i=0; aircraft != null && i<Math.min(count, 30); i++) {
                    JSONObject a = aircraft.optJSONObject(i); if (a == null) continue;
                    String callsign = a.optString("flight", "").trim();
                    if (callsign.length()==0) callsign = a.optString("hex", "Desconocido");
                    result.append(callsign).append("\n");
                    result.append("Altitud: ").append(a.opt("alt_baro")).append(" ft · Velocidad: ").append(a.opt("gs")).append(" kt\n");
                    result.append("Rumbo: ").append(a.opt("track")).append("° · Distancia: ").append(a.opt("distance")).append(" km\n\n");
                }
                if (count == 0) result.append("No hay aeronaves detectadas en esta consulta. Puede deberse a cobertura ADS-B o a la ausencia de tráfico.");
                final String message = result.toString();
                runOnUiThread(() -> aircraftText.setText(message));
            } catch (Exception e) {
                final String message = "No se pudieron consultar los vuelos: " + e.getMessage() + "\nComprueba tu conexión e inténtalo de nuevo.";
                runOnUiThread(() -> aircraftText.setText(message));
            } finally { if (connection != null) connection.disconnect(); }
        });
    }

    @Override protected void onDestroy() { super.onDestroy(); executor.shutdownNow(); }
}
