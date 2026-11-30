# PULSO Probe P0 — mini app nativa de prueba

Prototipo aislado P0-nativo de la spec "Resolver YouTube desde el teléfono"
(PULSO). NO es la app PULSO y no la toca: paquete propio (`com.pulso.probe`),
sin su código, sin su keystore y sin su repo.

## Qué hace

Un botón "Probar los 7 presets". Por cada preset hace POST directo a
`youtubei/v1/player` con OkHttp (sin WebView, sin navegador, sin CORS),
probando clientes en orden **iOS → ANDROID → WEB → VISIONOS**, y muestra en
pantalla por preset: OK o el error exacto de YouTube, qué cliente lo
resolvió, tiempo, y si el formato de audio trae URL directa (sin mostrar
URLs completas). Mide arranque en frío (primera vuelta) y en caliente
(botón "Probar otra vez"). Botón "Copiar resultados" en texto plano.

- NO reproduce audio, NO descifra firmas (si un formato trae
  `signatureCipher` lo reporta como "necesita descifrado"), NO mintea
  PO token, NO usa cuenta de Google ni cookies (sesión anónima).
- La clave de la API es la clave pública de Innertube (WEB) que usan
  youtubei.js y yt-dlp; no es un secreto.

## Hallazgos locales que fijaron la escalera (2026-11-30, IP no-Hetzner)

- **iOS: OK con URL directa de audio** (AAC itag 140).
- ANDROID: OK pero el audio solo viene por SABR (sin URL directa en
  `adaptiveFormats`); los formatos progresivos sí traen URL.
- WEB / MWEB / YTMUSIC: UNPLAYABLE ("Es necesario volver a cargar la
  página") sin sesión con PO token.
- VISIONOS: LOGIN_REQUIRED ("Inicia sesión para confirmar que no eres
  un bot") incluso desde IP buena.
- La prueba real es el Galaxy A56 de Luis (WiFi y datos).

## Compilación

GitHub Actions (`.github/workflows/build.yml`): JDK 17 + Android SDK 34 +
Gradle 8.7 (instalado por `setup-gradle`, sin wrapper en el repo). Cada
push a `main` publica un APK debug en un Release (`v0.1.0-<nº de corrida>`).

## Firma

Firma debug **por defecto de Gradle** (llave desechable generada en CI).
PROHIBIDO usar el keystore fijo de PULSO aquí: este APK nunca debe
instalarse encima de PULSO ni compartir su firma.
