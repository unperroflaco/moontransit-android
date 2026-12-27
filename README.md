# MoonTransit Android

Aplicación Android para explorar oportunidades de fotografía de tránsitos de aviones frente a la Luna.

## Versión 0.1.0

- Obtiene la ubicación del dispositivo con permiso del usuario.
- Calcula una posición lunar aproximada (azimut y altura).
- Consulta aeronaves ADS-B cercanas mediante la API pública de [adsb.lol](https://api.adsb.lol/).
- Muestra altitud, velocidad y rumbo cuando están disponibles.
- Compila un APK de depuración automáticamente con GitHub Actions.

**Importante:** esta primera versión es un prototipo de observación. Todavía no calcula intersecciones aparentes avión-Luna ni genera alertas. Estar cerca del observador no significa cruzar el disco lunar. La predicción de tránsitos requiere posición tridimensional, tiempo de observación, coordenadas topocéntricas y tamaño angular de la Luna.

## Compilar

En GitHub: pestaña **Actions** → **Build MoonTransit APK**. Al terminar, descarga el artefacto `MoonTransit-debug`.

## Permisos

La aplicación solicita ubicación aproximada o precisa para calcular la posición lunar y consultar el tráfico ADS-B alrededor del observador. La ubicación se utiliza en el dispositivo y se envía como coordenadas en la consulta a adsb.lol.

## Datos

La disponibilidad y cobertura ADS-B varían según la zona, la aeronave y los receptores terrestres. El servicio público puede modificar sus límites o condiciones.
