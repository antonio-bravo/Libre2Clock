# Libre2Clock Web Container (NAS & Render.com)

Aplicación web contenerizada para **Libre2Clock** con autenticación de Google, sincronización en tiempo real con **Cloud Firestore** y proxy opcional para consultar **LibreLinkUp** y **Dexcom Share** directamente desde el servidor.

## 1. Requisitos previos en Firebase Console (solo la primera vez)

Para que el inicio de sesión con Google funcione en tu navegador (NAS o Render.com):

1. Entra en [Firebase Console](https://console.firebase.google.com/) → proyecto **`libre2clock`**.
2. Ve a **Configuración del proyecto → Tus apps → Añadir aplicación → Web (`</>`)** y copia el **`apiKey`** y **`appId`**.
3. Ve a **Authentication → Settings → Authorized domains** y añade el origen desde el que accedes a la web:
   - La IP local de tu NAS (ej. `192.168.1.100` o la IP de tu red local).
   - El dominio o nombre de host de tu NAS (ej. `nas.tudominio.com` o `synology.local`).
   - Tu dominio de Render/producción (ej. `libre2clock-web.onrender.com`).

> **Importante para NAS**: Si intentas iniciar sesión desde un navegador usando `http://192.168.x.x:3000` sin haber añadido `192.168.x.x` a los *Authorized domains* en Firebase Console, Firebase rechazará el inicio de sesión con el error `auth/unauthorized-domain`.

## 2. Despliegue en tu NAS (Docker Compose)

```bash
cd docker
cp .env.example .env
# (Opcional) Rellena VITE_FIREBASE_API_KEY y VITE_FIREBASE_APP_ID en .env
docker compose up -d --build
```

Accede en `http://IP-DE-TU-NAS:3000`.

> [!WARNING]
> **NAS: usa HTTPS.** El token de sesión de Firebase y los datos de salud viajan en cada petición. Si expones el contenedor fuera de la red local, ponlo detrás de un proxy inverso con TLS (Caddy, Traefik, Nginx + Let's Encrypt) y no publiques el puerto 3000 directamente. El puerto 3000 en HTTP plano solo es aceptable dentro de la LAN.

### Variables de entorno del proxy (`/api/*`)

| Variable | Por defecto | Para qué sirve |
| :--- | :--- | :--- |
| `FIREBASE_PROJECT_ID` | `VITE_FIREBASE_PROJECT_ID` o `libre2clock` | Proyecto(s) de Firebase cuyos ID token se aceptan (separados por comas) |
| `ALLOWED_ORIGINS` | vacío | Orígenes extra permitidos para llamar a `/api` (separados por comas). Vacío = solo mismo origen |
| `TRUST_PROXY` | `1` | Saltos de proxy inverso de confianza para que los límites de peticiones vean la IP real. **Pon `TRUST_PROXY=0` si accedes al puerto 3000 directamente** (sin proxy inverso) |

Todas las rutas `/api/*` (salvo `/api/health`) exigen ahora un ID token de Firebase válido en la cabecera `Authorization: Bearer …`, rechazan las sesiones anónimas (el modo seguidor no puede usar el proxy) y tienen límite de peticiones (login 10/min, API 120/min, SOS 20/min).

## 3. Despliegue gratuito en Render.com

1. Sube este repositorio a GitHub.
2. En Render.com elige **New → Blueprint** (o **Web Service → Docker** con Root Directory = `docker`).
3. Añade las variables de entorno `VITE_FIREBASE_API_KEY` y `VITE_FIREBASE_APP_ID` (o configúralas desde el icono de engranaje en la web).
4. Render usará `/api/health` para comprobar que el contenedor está sano.
5. Si el frontend se sirve desde un dominio distinto al del proxy, añade `ALLOWED_ORIGINS=https://tu-dominio` en las variables de entorno. En Render, deja `TRUST_PROXY` en su valor por defecto (`1`).

## Reglas de Firestore

La web y la app Android comparten las reglas de [`../firestore.rules`](../firestore.rules). Despliégalas en la consola de Firebase (ver [`../firebase.md`](../firebase.md)) junto con esta versión.

## Funcionalidades incluidas (Fase 1)

- **Google Auth + Firestore Sync en tiempo real**: Lee y escribe en `users/{uid}/patients/{patientId}/...` exactamente igual que la app Android.
- **Dashboard**: Valor Dual `Real (Calibrada)`, flecha de tendencia, IOB Rápida/Lenta, FS/ISF, TIR 24h, CV%, días de sensor y gráfica interactiva (3h/6h/12h/24h).
- **Insulina & Calculadora de Bolo**: Decaimiento IOB en 4 fases, Regla de 450/1800, aviso de basal próxima a expirar (+20%), registro y borrado sincronizado.
- **Capilares**: Registro con captura automática de desviación respecto al sensor.
- **Informe AGP**: Percentiles 24h (P5, P25, P50, P75, P95), GMI, TIR/TAR/TBR, objetivos clínicos y exportación a PDF (`Imprimir / PDF`).
- **Modo Seguidor**: Canjea códigos de invitación generados desde la app Android.
- **Polling Directo Opcional**: Conecta LibreLinkUp o Dexcom Share desde el botón *Fuente Directa* para obtener lecturas cada 60s aunque el móvil esté apagado.
