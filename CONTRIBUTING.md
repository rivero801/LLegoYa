# Contribuir a LlegoYa

## Requisitos

- Git y acceso al repositorio del Grupo 75 en GitLab.
- El JDK indicado en `pom.xml` (actualmente Java 25).
- El Maven Wrapper incluido en el repositorio.

Cloná el proyecto con el comando del [README](README.md#instalación-y-despliegue) y entrá a la carpeta. En un clon existente, verificá con `git remote -v` que `origin` apunte al proyecto del Grupo 75. Comprobá el entorno con `java -version` y `.\mvnw.cmd -v` en Windows o `sh mvnw -v` en Linux.

## Ramas y commits

`main` es la rama estable. Usá una rama por tarea con el formato `tnn-descripcion-breve`, en minúsculas y con guiones. Creala desde `origin/main` después de actualizar las referencias.

```sh
git fetch origin
git switch --no-track -c t05-convenciones-git origin/main
```

Usá el formato `TNN tipo: descripción breve` para los commits. Los tipos admitidos son `feat`, `fix`, `docs`, `test`, `refactor`, `build` y `chore`.

```sh
git commit -m "T05 docs: definir el flujo de contribución"
```

## Merge Requests

Publicá la rama de tarea y abrí un MR por tarea hacia `main`. Usá el título `TNN - Resultado de la tarea`. En la descripción incluí:

- Enlace a la tarjeta y resumen de lo que cambió.
- Pruebas o verificaciones realizadas, sus resultados y el enlace al pipeline si existe.
- Módulos, contratos o configuraciones afectados.

Pedí aprobación a un compañero que no haya aportado commits al MR. Resolvé las observaciones antes del merge. Si incorporás cambios sustanciales después de la aprobación, pedí que revise la versión actualizada.

Antes de integrar, ejecutá estos comandos desde tu rama de tarea:

```sh
git fetch origin
git merge origin/main
```

Si hay conflictos, coordiná la resolución con el responsable del código afectado. Revisá el resultado, repetí las pruebas pertinentes y publicá la rama actualizada. Integrá desde el MR cuando estén completas las verificaciones y la revisión.

## Definición de terminado

Marcá la tarea como **Completada** cuando se cumplan las seis condiciones:

1. El entregable cumple los criterios de aceptación de la tarjeta.
2. Pasan las verificaciones pertinentes. Para cambios de código, ejecutá `.\mvnw.cmd verify` en Windows o `sh mvnw verify` en Linux. Para tareas exclusivamente documentales, el build puede figurar como **No aplica** con una justificación y el resultado de la revisión del contenido, los enlaces o los comandos afectados.
3. La documentación afectada refleja el cambio.
4. Un compañero independiente revisó y aprobó la versión final.
5. El MR se integró a `main`.
6. La tarjeta registra el enlace al MR y la evidencia de verificación.

Si una comprobación obligatoria queda bloqueada, registrá el motivo y mantené la tarjeta pendiente.

## Trabajo entre microservicios

- Mantené la lógica de negocio y las entidades en el módulo responsable. Reservá Commons para los tipos y utilidades compartidos que el equipo haya acordado.
- Coordiná antes de cambiar Commons, el POM raíz, esquemas de base de datos o contratos REST. Si cambia un contrato compartido, acordá el cambio con los responsables de los consumidores, pediles revisión y verificá el impacto.
- Enlazá las dependencias entre tarjetas e integrá primero los cambios de los que depende una tarea.

## Configuración recomendada de GitLab

El equipo acuerda integrar por MR y exigir una revisión independiente incluso cuando GitLab no pueda bloquear un merge sin aprobación.

- **Protección de `main`.** En las reglas de la rama, configurar **Allowed to push and merge** en **No one**, desactivar force push y limitar **Allowed to merge** a Maintainers. Designar un Maintainer de respaldo y revisar las reglas heredadas o por patrón.
- **Aprobaciones.** Si la edición ofrece aprobaciones obligatorias, exigir una y excluir al autor y a quienes aportaron commits. Si las aprobaciones son opcionales, el Maintainer comprueba la revisión en el MR antes de integrarlo.
- **Verificaciones.** Activar el requisito de pipeline exitoso cuando exista un pipeline que corra en todos los MRs. Mientras tanto, registrar las verificaciones en el MR.

Estas son recomendaciones. La edición de la instancia y la configuración efectiva del proyecto quedan por verificar.
