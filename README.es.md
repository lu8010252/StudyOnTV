<div align="center">

# StudyOnTV · Control parental educativo para Android TV, Google TV, tabletas y móviles

### Estudiar antes de ver la tele · Haz visible cada avance de tus hijos

**Aprende primero. Mira después.** · Control parental y límite de tiempo de pantalla para niños en Android TV, Google TV, tabletas y móviles, sin servidor propio ni nube obligatoria

[![Stars](https://img.shields.io/github/stars/chadyi/StudyOnTV?style=for-the-badge&logo=github&label=Stars)](https://github.com/chadyi/StudyOnTV/stargazers)
[![Release](https://img.shields.io/github/v/release/chadyi/StudyOnTV?style=for-the-badge&label=Release)](https://github.com/chadyi/StudyOnTV/releases/latest)
[![Website](https://img.shields.io/badge/Sitio%20Web-Demo%20en%20l%C3%ADnea-d8f45c?style=for-the-badge)](https://chadyi.github.io/StudyOnTV/en/)
[![Platform](https://img.shields.io/badge/Android-5.0%2B-3DDC84?style=for-the-badge&logo=android)](https://github.com/chadyi/StudyOnTV)
[![License](https://img.shields.io/badge/license-Solo%20Uso%20Personal-orange?style=for-the-badge)](./LICENSE)

[![Trendshift: #1 Kotlin Repository of the Day](https://trendshift.io/api/badge/trendshift/repositories/338664/daily?language=Kotlin)](https://trendshift.io/repositories/338664)
[![Trendshift: #9 Kotlin Repository of the Week](https://trendshift.io/api/badge/trendshift/repositories/338664/weekly?language=Kotlin)](https://trendshift.io/repositories/338664)

</div>

---

[简体中文](./README.md) · [繁體中文](./README.zh-TW.md) · [English](./README.en.md) · [Tiếng Việt](./README.vi.md) · [日本語](./README.ja.md) · [한국어](./README.ko.md) · **Español** · [Français](./README.fr.md) · [Deutsch](./README.de.md) · [Русский](./README.ru.md) · [ไทย](./README.th.md) · [Bahasa Indonesia](./README.id.md)

---

**StudyOnTV** es una aplicación gratuita y local de **control parental para Android TV / Google TV** y **límite de tiempo de pantalla para niños**. En lugar de bloquear el televisor o la tableta sin más, los niños deben completar **cuestionarios sin conexión** o repasar **tarjetas de repetición espaciada** para desbloquear su tiempo de pantalla diario.

---

## Descarga e instalación

Elige el paquete APK correspondiente según el dispositivo (todos comparten el mismo formato de banco de preguntas y reglas):

- [**Descargar desde GitHub Releases (última versión, incluye todos los APK)**](https://github.com/chadyi/StudyOnTV/releases/latest)
  - **Edición TV (`*-tv-release.apk`)**: para Android TV, Google TV, TV Box y proyectores (Xiaomi TV, Sony, TCL, Nvidia Shield, Chromecast con Google TV, etc.).
  - **Edición Móvil / Tableta (`*-mobile-release.apk`)**: para teléfonos y tabletas Android que usan los niños.
  - **App Padres (`*-parent-release.apk`)**: app ligera para el teléfono Android de los padres que descubre dispositivos en la red local e **instala y configura permisos en el televisor de forma inalámbrica sin USB ni PC**.
  - **Edición de privacidad local EU (`*-localOnly-*`)**: compilación estricta sin conexiones externas (GDPR / 100 % sin conexión a internet) que bloquea cualquier petición saliente a la red pública.

**Cómo empezar**:
- **Móvil / Tableta del niño**: descarga e instala directamente el APK de la edición Móvil / Tableta.
- **Android TV / Google TV**: si tienes un teléfono Android, instala **StudyOnTV Padres**, activa las Opciones de desarrollador y la Depuración de red en el TV, y usa el asistente inalámbrico en el mismo Wi-Fi para instalar el APK y conceder los permisos con un toque. También puedes instalarlo por USB o ADB desde el ordenador.
- **Padres con iPhone / PC**: no hace falta instalar app para padres; escanea el código QR o abre la dirección LAN indicada en el navegador.

En el primer inicio, configura una contraseña de administrador y concede los permisos necesarios (o prueba primero el **Modo solo estudio** sin permisos). Al actualizar, instala la nueva versión encima sin desinstalar la anterior para conservar tus preguntas y el historial.

👉 **[Guía completa de instalación y depuración por marcas de TV → docs/install.md](./docs/install.md)**

---

## Qué puede hacer

Los niños completan primero sus tareas de estudio para desbloquear el tiempo de pantalla; cuando se agota el tiempo, aparece una nueva tarea educativa. Tabletas y móviles admiten pantalla táctil, fórmulas LaTeX, entrada por voz y escritura a mano; en el televisor todo se maneja cómodamente con el control remoto. Los bancos de preguntas, reglas, registros de uso y el grupo de práctica extra se guardan localmente en el dispositivo.

- **Cuestionarios sin conexión y tipos flexibles**: selección única, selección múltiple, verdadero/falso, rellenar huecos y preguntas abiertas; los enunciados y opciones admiten **fórmulas LaTeX** renderizadas sin conexión.
- **Múltiples modos de aprendizaje**: rondas por bloques, racha de aciertos seguidos, práctica libre y **tarjetas de repetición espaciada** (estilo Ebbinghaus). Configura el porcentaje de acierto y la cantidad de preguntas por ronda.
- **Franjas horarias flexibles**: elige entre «Solo disponible en este horario» o «Solo requiere estudiar en este horario» (ideal para que los adultos vean la tele libremente durante el día y activar el control infantil por la tarde).
- **Recompensas por estrellas**: asigna recompensas en minutos distintas para preguntas de 1 a 5 estrellas, respetando siempre el límite diario máximo.
- **Práctica extra acumulada**: al superar un umbral de errores, se añaden preguntas extra que persisten entre días y reinicios hasta que el niño las responde correctamente.
- **Corrección de respuestas abiertas y escritura a mano**: corrección manual por los padres, mediante agentes como WorkBuddy / Codex, o vía API de IA compatible (DeepSeek, OpenAI, Gemini, Ollama local, etc.) con prueba de conexión integrada.
- **Repetición espaciada**: al activarla en las reglas, prioriza las tarjetas pendientes de repaso según su curva de memoria, ampliando el intervalo al acertar y acortándolo al fallar.
- **Control remoto de TV y gestión de audio**: navegación completa con cruceta (D-pad). Al aparecer la pantalla de estudio, pausa la reproducción multimedia y solicita el foco de audio (silenciando si es necesario), restaurando el volumen original al desbloquear.
- **Protección contra cambios y desinstalación**: opción para bloquear los Ajustes del sistema durante el horario restringido (desbloqueable 2 min con contraseña parental), protección opcional de Administrador de dispositivos contra desinstalación y ocultación del icono en el lanzador.
- **Edición de privacidad local (GDPR)**: la variante `-PlocalOnly=true` impide cualquier tráfico externo de actualizaciones, bancos en línea o IA en la nube, garantizando privacidad total en el hogar.
- **12 idiomas integrados**: detecta automáticamente el idioma del sistema en TV, móvil, app de padres y panel web (español, inglés, chino, francés, alemán, japonés, coreano, vietnamita, ruso, tailandés e indonesio), con cambio manual en Ajustes.

[Modos de juego](./docs/gameplay.md) · [Funciones recientes](./docs/feature-requests.md) · [Recuperación en segundo plano](./docs/background-recovery.md) · [Compatibilidad de plataformas](./docs/platform-support.md) · [API de bancos e IA](./docs/ai-api.md) · [Automatización del hogar](./docs/integration.md) · [Integración con Home Assistant](./docs/home-assistant.md) · [Acceso remoto](./docs/remote-access.md) · [Banco de ejemplo](./data/banks/open-play.json) · [Formato de preguntas](./docs/question-format.md)

---

## Capturas de pantalla

<div align="center">
<img src="./docs/screenshots/es/tablet-hub.png" width="780" alt="Centro de estudio autónomo"><br><sub>Centro de estudio · Repaso de memoria, estudio de errores, tarjetas y práctica por rondas</sub><br><br>
<img src="./docs/screenshots/es/tablet-quiz.png" width="780" alt="Cuestionario en tableta con fórmulas y voz"><br><sub>Estudio en tableta · Fórmulas LaTeX, entrada por voz y texto</sub><br><br>
<img src="./docs/screenshots/es/tablet-handwriting.png" width="780" alt="Escritura a mano en tableta"><br><sub>Escritura a mano integrada · Enviable a padres, agentes o modelos multimodales</sub><br><br>
<table><tr>
<td align="center"><img src="./docs/screenshots/es/phone-quiz.png" width="280" alt="Cuestionario en móvil"><br><sub>Estudio en móvil · Comparte bancos y reglas con la tableta</sub></td>
<td align="center"><img src="./docs/screenshots/es/parent-review.png" width="280" alt="Revisión parental y configuración de IA"><br><sub>Revisión parental y corrección automática con IA</sub></td>
</tr></table>

<br>

<img src="./docs/screenshots/es/tv-quiz.png" width="780" alt="Cuestionario en Android TV">
<br><sub>Cuestionario en TV · Selección con control remoto y lectura en voz alta</sub>

<br><br>

<img src="./docs/screenshots/es/tv-flashcard.png" width="780" alt="Tarjetas de repetición espaciada en Android TV">
<br><sub>Tarjetas de repetición espaciada · Consulta la explicación y programa el próximo repaso</sub>

<br><br>

<table><tr>
<td align="center"><img src="./docs/screenshots/es/parent-home.png" width="220" alt="Inicio de padres y desbloqueo temporal"><br><sub>Panel de inicio · Desbloqueo rápido e historial de 7 días</sub></td>
<td align="center"><img src="./docs/screenshots/es/parent-wrongbook.png" width="220" alt="Cuaderno de errores y práctica extra"><br><sub>Cuaderno de errores · Añadir al grupo de práctica extra</sub></td>
<td align="center"><img src="./docs/screenshots/es/parent-ai-generate.png" width="220" alt="Generación de preguntas similares con IA"><br><sub>Generación con IA · Crea variantes a partir de errores</sub></td>
</tr></table>

<br>

<table><tr>
<td align="center"><img src="./docs/screenshots/es/parent-log.png" width="280" alt="Diagnóstico de aprendizaje y dominio por materia"><br><sub>Diagnóstico · Madurez de memoria y dominio por materia</sub></td>
</tr></table>

<br>

<img src="./docs/screenshots/es/parent-desktop.png" width="780" alt="Panel de administración parental en ordenador"><br><sub>Gestión desde PC · Reglas, bancos de preguntas, revisión y progreso</sub>

</div>

---

## Qué pueden configurar los padres

| Ajuste | Descripción |
|---|---|
| Límite diario de pantalla | Al superarlo, el dispositivo queda bloqueado hasta el día siguiente |
| Desbloqueo por ronda | Cuántos minutos se desbloquean al completar una ronda de estudio |
| Preguntas por ronda | Cantidad de preguntas requeridas en cada ronda |
| Porcentaje de acierto | Porcentaje mínimo de respuestas correctas para aprobar |
| Máximo de rondas diarias | Al completar el máximo de rondas, se bloquea por el resto del día |
| Horarios y reglas semanales | Franjas de 30 min por día, modo estricto o estudio-solo-en-horario, días festivos y zona horaria |
| Protección de Ajustes | Bloquea Ajustes del sistema durante el control; desbloqueo temporal de 2 min con contraseña |
| Repetición espaciada | Prioriza preguntas vencidas según curva de memoria antes de sacar preguntas nuevas |
| Prioridad de errores | Vuelve a presentar antes las preguntas falladas hasta acertarlas |
| Modos de práctica | Rondas por bloques, racha de aciertos seguidos o práctica libre |
| Recompensas por estrellas | Minutos ganados según dificultad de 1 a 5 estrellas |
| Práctica extra por errores | Umbral de fallos acumulados y número de preguntas extra añadidas |
| Corrección abierta | Padres, agentes o API de IA con nota mínima y rúbrica personalizada |

---

## Bancos de preguntas

- Crea, edita y elimina preguntas desde el panel web en el móvil con efecto inmediato.
- **Bancos en línea**: importa bancos compartidos desde el panel («Bancos → Bancos en línea») o añade tu propia fuente.
- **Exportar e importar JSON**: comparte fácilmente bancos completos con otros padres.
- Incluye 50 preguntas iniciales de ejemplo; también puedes usar la [documentación de API](./docs/ai-api.md) para que un agente de IA genere e importe preguntas directamente en el dispositivo.

---

## Cómo funciona

```
App en dispositivo supervisado (APK Móvil/Tableta o APK TV)
├── Páginas integradas: cuestionarios / pantalla de bloqueo / emparejamiento QR (sin conexión)
├── Servidor HTTP integrado: puerto 8099 en la red local (LAN)
└── SQLite local: reglas + banco de preguntas + registros de estudio

Teléfono u ordenador de los padres
└── Escanea el QR → http://<IP-del-dispositivo>:8099/admin/ → Ingresa contraseña de administrador
```

La contraseña de administrador se configura en el primer uso. El código QR solo abre la dirección local; tanto el panel web como las API requieren autenticación. No existe nube propia ni cuentas de usuario obligatorias.

---

## Preguntas frecuentes (FAQ)

**P: ¿Qué pasa si mi hijo fuerza el cierre de la app?**
R: Activa Mostrar sobre otras apps, Accesibilidad y permite la ejecución en segundo plano sin optimización de batería. Si el sistema o el usuario detienen la app por la fuerza, al volver a abrirla se restaurará el control.

**P: ¿Se inicia automáticamente al encender el televisor?**
R: La app escucha los eventos de arranque del sistema y arranque rápido. Completa la configuración inicial y habilita el inicio automático en los ajustes del fabricante. Ten en cuenta que algunos TV entran en suspensión en lugar de apagarse por completo; consulta la [guía de instalación](./docs/install.md).

**P: ¿Qué dispositivos son compatibles?**
R: Tabletas, teléfonos y televisores con Android 5.0 o superior. Consulta la lista de modelos probados en [compatibilidad de dispositivos](./docs/device-compat.md).

**P: ¿Se envían datos a internet?**
R: Los bancos de preguntas y el historial se guardan únicamente en el dispositivo. Solo se envían preguntas y respuestas al proveedor que configures si activas la corrección con IA. Para máxima privacidad (GDPR), usa la **edición Local-Only (`-PlocalOnly=true`)** sin conexiones externas. Consulta también [notas de analítica](./docs/analytics.md).

**P: ¿Pierdo mis datos si cambio de televisor?**
R: Puedes exportar el banco de preguntas y copias de seguridad en JSON desde el panel parental e importarlos en el nuevo dispositivo.

👉 **[Ver FAQ completo y guía en la web oficial](https://chadyi.github.io/StudyOnTV/en/faq/)**

---

## Arquitectura técnica

| Capa | Tecnología |
|---|---|
| Android nativo | Kotlin, sin dependencias de terceros |
| Páginas de estudio | JavaScript ES5 puro + CSS (compatible con WebView antiguos) |
| Panel parental | React + shadcn/ui |
| Almacenamiento local | SQLite integrado en Android |
| Comunicación LAN | Kotlin `ServerSocket`, HTTP/1.1 |

---

## Comunidad y agradecimientos

- [LINUX DO](https://linux.do) **xiuweng**: soporte para móviles, gesto oculto para abrir el panel parental y práctica extra acumulada persistente tras reinicios.
- [LINUX DO](https://linux.do) **free-swimming**: niveles de dificultad por estrellas y recompensas diferenciadas.
- **[Issue #2](https://github.com/chadyi/StudyOnTV/issues/2)**: cambio de contraseña, preajustes de IA con prueba de conexión y carga bajo demanda de gráficos y fórmulas.
- **[Issue #3](https://github.com/chadyi/StudyOnTV/issues/3)**: resultados y explicaciones debajo de la pregunta con avance manual y mejor gestión de audio en segundo plano.
- **[Issue #4](https://github.com/chadyi/StudyOnTV/issues/4)**: separación entre horario disponible y horario de estudio, tiempo libre, protección contra desinstalación opcional y silencio de respaldo.
- **[Issue #5](https://github.com/chadyi/StudyOnTV/issues/5)**: documentación sobre inicio automático tras encendido.
- **[@yuandygo](https://github.com/yuandygo)** ([Issue #134](https://github.com/chadyi/StudyOnTV/issues/134)): mejora integral de textos de reglas para hacerlos claros y naturales para las familias.
- **[@WillRao](https://github.com/WillRao)** ([Issue #136](https://github.com/chadyi/StudyOnTV/issues/136)): cuaderno de errores y prioridad de errores en la práctica.

Este proyecto reconoce y agradece el apoyo de la comunidad [LINUX DO](https://linux.do).

---

## Licencia

El código fuente está disponible para consulta. **Uso exclusivamente personal y familiar**; prohibido el uso comercial y la redistribución. Si encuentras algún error o tienes sugerencias, abre un issue en [GitHub Issues](https://github.com/chadyi/StudyOnTV/issues).

Para licencias comerciales, contacta al autor a través de [GitHub Issues](https://github.com/chadyi/StudyOnTV/issues).

Consulta también [LICENSE](./LICENSE) y [THIRD_PARTY_NOTICES.md](./THIRD_PARTY_NOTICES.md).
