# Reglas de Seguridad de Cloud Firestore (Libre2Clock)

Las reglas oficiales de Firestore de Libre2Clock viven en el fichero [`firestore.rules`](./firestore.rules) de la raíz del repositorio. La consola de Firebase **debe** tener desplegado exactamente ese contenido: la app Android y la web dependen de él para compartir datos con cuidadores/seguidores.

> [!NOTE]
> Guardar las reglas en el repositorio es una **buena práctica** estándar. No contienen claves privadas, contraseñas ni secretos, sino la lógica de permisos del servidor de Google Firestore.

---

## Cómo desplegarlas

Opción A — Consola de Firebase:

1. Entra en [Firebase Console](https://console.firebase.google.com/) → proyecto **`libre2clock`**.
2. Ve a **Firestore Database → Reglas**.
3. Copia el contenido de `firestore.rules`, pégalo sobre el editor y pulsa **Publicar**.

Opción B — CLI de Firebase (desde la raíz del repositorio):

```bash
npm install -g firebase-tools
firebase login
firebase use libre2clock
firebase deploy --only firestore:rules
```

> [!IMPORTANT]
> **La app Android y la web deben desplegarse a la vez que las reglas.** Los códigos de invitación antiguos (6 caracteres y sin el campo `usedBy`) dejan de poder canjearse: hay que generar otros nuevos desde la app.

---

## Modelo de permisos

### 1. Invitaciones (`share_invites/{codigo}`)

| Operación | Quién | Condiciones |
| :--- | :--- | :--- |
| `get` (un código concreto) | Cualquier sesión autenticada | El código es de 12 caracteres (32¹² combinaciones): no se puede adivinar |
| `list` | Solo el propietario | `resource.data.ownerUid == request.auth.uid` |
| `create` | Solo el paciente | A su nombre, `active == true`, caducidad opcional (si se indica, debe ser futura; sin límite máximo), `usedBy == []` |
| `update` (canjear) | Seguidor autenticado | Solo puede añadir **su propio uid** a `usedBy`; no puede cambiar propietario, paciente, caducidad ni estado; un código de un solo uso no se puede canjear dos veces |
| `delete` | Solo el propietario | — |

### 2. Seguidores (`users/{uid}/followers/{followerUid}`)

| Operación | Quién | Condiciones |
| :--- | :--- | :--- |
| `read` | El paciente o el propio seguidor | — |
| `create` | Solo el propio seguidor | `followerUid == request.auth.uid`, `active == true` y un `inviteCode` válido: emitido por ese paciente, activo, sin caducar y con el uid del seguidor ya registrado en `usedBy` |
| `update` / `delete` (revocar) | Solo el paciente | — |

### 3. Datos de salud (`users/{uid}/patients/{patientId}/{document=**}`)

- **Escritura:** única y exclusivamente el paciente (`request.auth.uid == userId`).
- **Lectura:** el paciente o un seguidor con `active == true` en su lista de seguidores.

---

## Garantías

1. **Escritura protegida:** nadie salvo el paciente puede escribir, modificar o eliminar glucosa, insulina o capilares en la nube. Los seguidores tienen acceso de solo lectura.
2. **Cero registro para seguidores:** el seguidor usa **Firebase Anonymous Auth** de forma transparente, sin crear cuenta ni dar datos personales.
3. **Revocación inmediata:** si el paciente marca `active = false` o elimina a un seguidor, las reglas cortan el acceso de lectura al instante.
4. **Sin acceso por invitación caducada o ajena:** un código solo sirve para el paciente que lo emitió, mientras esté activo y antes de su caducidad (30 días por defecto, máximo 1 año).
5. **Sin enumeración de códigos:** un tercero no puede listar `share_invites`; solo leer un código concreto que ya conoce.

---

## Historial

- **Versión anterior (2025):** permitía a cualquier sesión autenticada leer y actualizar cualquier invitación y crear su propio documento de seguidor. Con autenticación anónima, eso permitía a un tercero darse de alta como seguidor de cualquier paciente y leer sus datos de salud. Sustituida por `firestore.rules`.
