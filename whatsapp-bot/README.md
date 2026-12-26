# 🤖 Bot Webhook de WhatsApp para Libre2Clock

Servidor privado en Node.js que recibe en segundo plano las alertas SOS de hipoglucemia desde la aplicación **Libre2Clock** y las publica automáticamente en tu **Grupo de WhatsApp** sin intervención del usuario ni toques de pantalla.

---

## 🛠️ Requisitos Previos
1. Una cuenta gratuita en **[GitHub](https://github.com)** con este repositorio subido.
2. Una cuenta gratuita en **[Render.com](https://render.com)**.
3. Una cuenta de WhatsApp (personal o con un número secundario).

---

## 🚀 Guía de Despliegue Paso a Paso en Render.com

1. Entra en tu panel de **[Render.com](https://dashboard.render.com)**.
2. Pulsa el botón azul **New +** (arriba a la derecha) y selecciona **Web Service**.
3. Elige la opción **Build and deploy from a Git repository** y pulsa *Next*.
4. Conecta tu cuenta de GitHub y selecciona tu repositorio `Libre2Clock`.
5. Rellena los campos del formulario con la siguiente configuración exacta:

| Campo | Valor a Introducir |
| :--- | :--- |
| **Name** | `libre2clock-whatsapp-bot` |
| **Region** | `Frankfurt (EU)` *(o la más cercana)* |
| **Branch** | `main` *(o `master`)* |
| **Root Directory** | `whatsapp-bot` ⚠️ *(¡Esencial! Indica la subcarpeta)* |
| **Runtime** | `Node` |
| **Build Command** | `npm install` |
| **Start Command** | `npm start` |
| **Instance Type** | `Free` ($0 / mes) |

6. Haz clic en el botón azul **Create Web Service**.
7. Antes de que termine el despliegue, ve a la pestaña **Environment** y añade estas dos variables (valores largos y aleatorios, por ejemplo generados con `openssl rand -hex 24`):

| Variable | Para qué sirve |
| :--- | :--- |
| `SOS_WEBHOOK_SECRET` | Secreto compartido que la app envía en la cabecera `X-Libre2Clock-Secret`. Sin él, el bot rechaza cualquier alerta SOS. |
| `ADMIN_PASSWORD` | Contraseña (usuario `admin`) de las páginas de estado, código QR y lista de grupos. |

> [!IMPORTANT]
> Si no defines `SOS_WEBHOOK_SECRET` o `ADMIN_PASSWORD`, el bot genera valores temporales en cada arranque y los muestra en los logs. Funciona, pero tendrás que actualizar el secreto en la app cada vez que el servicio se reinicie.

---

## 📱 Vinculación con WhatsApp (Paso Único)

1. Una vez creado el servicio, ve a la pestaña **Logs** en el panel de Render..
2. Verás aparecer un **código QR** dibujado en los logs del servidor.
3. En tu teléfono móvil, abre **WhatsApp**:
   * Toca en los tres puntos (o Ajustes) ➔ **Dispositivos vinculados**.
   * Selecciona **Vincular un dispositivo** y escanea el código QR de la pantalla de Render.
4. En los logs de Render aparecerá el mensaje:  
   `✅ Bot de WhatsApp listo, conectado y en línea!`.

---

## 👥 Obtener el ID del Grupo de WhatsApp

1. Añade la cuenta de WhatsApp que acabas de vincular a tu **Grupo de WhatsApp** de emergencias (ejemplo: *"Familia Alertas Glucosa"*).
2. Dentro del grupo de WhatsApp, escribe el comando:
   ```text
   /id
   ```
3. El bot te responderá inmediatamente en el grupo con su ID único:
   ```text
   📍 ID de este Grupo de WhatsApp:
   120363012345678901@g.us
   ```
4. Copia ese ID (incluyendo el `@g.us`).

---

## ⚙️ Configuración en la App Libre2Clock

1. Abre **Libre2Clock** en tu móvil Android.
2. Ve a **Ajustes** ➔ **Contactos y Alertas SOS**.
3. En el campo **URL de Webhook Personalizado**, pega la URL pública que te asignó Render.com añadiendo `/sos-webhook`:
   ```text
   https://libre2clock-whatsapp-bot.onrender.com/sos-webhook
   ```
4. En el campo **Secreto del webhook (Opcional)**, pega el mismo valor que pusiste en `SOS_WEBHOOK_SECRET` en Render. Si el campo queda vacío, el bot rechazará la alerta con `401`.
5. Edita o añade tu contacto de emergencia en la lista:
   * **Nombre:** *Grupo Familiar WhatsApp*
   * **ID de Grupo de WhatsApp:** Pegas el ID copiado previamente (`120363012345678901@g.us`).
   * **Canales:** Marca la casilla **WhatsApp**.
6. Pulsa **Guardar**.
7. Haz clic en **Probar Alerta SOS Completa** para verificar que el mensaje llega al instante a tu grupo de WhatsApp.

> [!NOTE]
> La URL del webhook debe ser **HTTPS** (la app rechaza `http://`). El cuerpo que envía la app incluye `message`, `group_id`, `glucose`, `timestamp` y, si la ubicación está activada, `latitude`, `longitude` y `map_url`.

---

## 🔒 Seguridad y Privacidad

* Tu servidor en Render es **100% privado e independiente**.
* Toda la configuración de IDs de grupo reside únicamente dentro de tu app Libre2Clock en tu teléfono.
* El bot no almacena datos de salud ni historiales de glucosa, y ya no registra valores de glucosa ni IDs de destino en los logs.
* `POST /sos-webhook` exige la cabecera `X-Libre2Clock-Secret` (comparación en tiempo constante) y está limitado a 30 peticiones por minuto por IP.
* Las páginas `/`, `/qr`, `/groups` y `/api/groups` requieren HTTP Basic (usuario `admin` + `ADMIN_PASSWORD`). `/health` es público para el health check de Render.
* El nombre de los grupos se escapa antes de pintarse en HTML (evita inyección de HTML desde nombres de grupo).
