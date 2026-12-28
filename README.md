# MoonTransit Android

Aplicación Android experimental para detectar oportunidades de fotografía de tránsitos de aviones frente a la Luna.

## Versión 0.2.0

- Obtiene la ubicación del dispositivo con permiso del usuario.
- Calcula la posición aparente aproximada de la Luna (azimut y altura) para la ubicación y hora actuales.
- Consulta aeronaves ADS-B cercanas mediante la API pública de [adsb.lol](https://api.adsb.lol/).
- Filtra aeronaves con coordenadas, altitud, rumbo y velocidad disponibles.
- Proyecta la trayectoria de cada aeronave durante los próximos 180 segundos suponiendo que mantiene rumbo, velocidad y altitud.
- Convierte la posición tridimensional estimada de la aeronave a coordenadas horizontales del observador y compara su separación angular con la Luna.
- Muestra candidatos cuya separación mínima estimada es inferior a 0,30 grados.

## Limitaciones importantes

Esta es una predicción experimental, no una garantía de tránsito. El modelo usa una órbita lunar simplificada y extrapolación lineal de la trayectoria ADS-B; no incorpora maniobras, cambios de altitud, incertidumbre de los receptores ni un modelo de refracción atmosférica. El umbral de 0,30° es orientativo y no modela con precisión el tamaño angular de cada avión. Los datos ADS-B pueden llegar con retraso o faltar. La app no envía todavía notificaciones automáticas: hay que abrirla y pulsar «Buscar tránsitos lunares».

La ausencia de candidatos no descarta un tránsito: puede haber aeronaves sin cobertura o fuera de la ventana de tres minutos. Confirma visualmente cualquier candidato.

## Compilar

En GitHub: pestaña **Actions** → **Build MoonTransit APK**. Al terminar, descarga el artefacto `MoonTransit-debug`.

## Permisos y privacidad

La aplicación solicita ubicación aproximada o precisa. La ubicación se utiliza en el dispositivo para los cálculos y se envía como coordenadas en la consulta a adsb.lol. No se necesita una clave API.
