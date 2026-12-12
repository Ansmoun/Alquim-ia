# PENDIENTES — Alquim-ia — lista ALFA

> Actualizada: 2026-12-12 · Origen: cuartel (`Ansmoun/Central-`) · La mantiene el COORD
> Fuentes: `PRODUCTO.md` (§10 fases M1–M5), `ai/DECISIONES.md`, issue #1 de
> `Ansmoun/Central-` (nombre neutro del APK)

**Cómo usar esta lista**: mapa de pendientes de la app dividido por rol.
Asignación TENTATIVA — la fija el COORD en cada `ORDEN-ALFA-<fecha>.md`.
Antes de empezar:
1. Órdenes universales: <https://github.com/Ansmoun/Central-/blob/main/ordenes/universales/ORDEN-UNIVERSAL.md>
2. Normas de este repo: <https://github.com/Ansmoun/Central-/blob/main/ordenes/Alquim-ia/NORMAS.md>
3. `README.md` y `PRODUCTO.md` (principios: offline-first, todo data-driven,
   el modelo es un tool-caller, la UI es sustituible)

## Estado

M1 (núcleo data-driven) en curso en la rama `vibe/limpiar-rooteo-spes-ab9b0f`
(PR #2: limpieza total del kit de rooteo spes; el código de la app permanece).
Cada fase termina en APK instalable y probado en el teléfono — nunca hay un
"fase terminada" sin eso.

## Pendientes ALFA

### Renombrado del APK (bloqueado a permiso del admin)

- [ ] Renombrar la APK a un nombre neutro (propuesta por defecto:
      `com.alquim.ia`; decidir en `Central-` issue #1). REQUIERE PERMISO
      EXPRESO del admin — no ejecutar sin él.

### M3 — Skills

- [ ] Framework de skills
- [ ] Clima / hora / alarma / recordatorios
- [ ] Overlay de alarma

## Regla de reloj

Sesión de 7h30; a las 5h de reloj, modo cierre (unidad, commit, ESTADO, REPORTE).
Push mínimo cada 20 min. El detalle vive en `Central-/PROTOCOLO.md`.
