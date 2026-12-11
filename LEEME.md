# Lunita 🎀: cómo convertirla en APK (gratis y sin anuncios)

Esta carpeta es el proyecto Android completo de Lunita. GitHub lo convierte en un archivo **Lunita.apk** automáticamente, en unos 5 minutos, sin pagar nada y sin anuncios.

## Una sola vez (desde la laptop)

1. Entra a **github.com** y crea una cuenta gratis (o inicia sesión).
2. Arriba a la derecha toca **+ → New repository**.
   - Nombre: `lunita`
   - Puede ser **Public** (más fácil para descargar) o **Private** (tendrás que iniciar sesión en GitHub desde el celular para bajar el APK).
   - Toca **Create repository**.
3. En la página del repositorio vacío toca el enlace **uploading an existing file**.
4. Descomprime este zip. Abre la carpeta `Lunita` y **arrastra TODO lo que hay adentro** (las carpetas `app`, `.github` y los archivos sueltos) a la página de GitHub.
5. Abajo toca **Commit changes** y espera a que suba.
6. Ve a la pestaña **Actions**. Verás "Construir APK de Lunita" girando 🟡. Cuando salga ✅ (unos 5 minutos), el APK ya está listo.

> Si en **Actions** no aparece nada, es porque la carpeta oculta `.github` no se subió. Arréglalo así: **Add file → Create new file**, escribe como nombre `.github/workflows/build.yml`, pega todo el contenido del archivo `COPIA-build.yml.txt` y toca **Commit changes**.

## Instalar en el celular

1. En el celular abre: `https://github.com/TU-USUARIO/lunita/releases/latest`
2. Toca **Lunita.apk** para descargarlo.
3. Ábrelo. Si Android pregunta, permite **"Instalar apps de fuentes desconocidas"** para Chrome o para Archivos.
4. Abre Lunita y acepta el permiso de **notificaciones** (para los recordatorios).

## Actualizar más adelante

Cuando cambies algo (por ejemplo, el archivo `app/src/main/assets/www/index.html`), súbelo de nuevo a GitHub. Se crea un APK nuevo y lo instalas **encima** del anterior: tus datos se conservan.

⚠️ **No borres ni cambies `app/lunita.jks`.** Es la "firma" de tu app. Si cambia, el celular no te dejará actualizar sin desinstalar, y al desinstalar se borran los datos. Igual, haz un **Respaldo** en Ajustes de vez en cuando.

## Qué hace la versión APK

- Funciona **sin internet** y **sin anuncios**. Tus datos se quedan solo en tu celular.
- **Recordatorios**: cada día a la hora que elijas, 2 días antes de tu regla, el día que debería llegar y al empezar tu ventana fértil.
- El **informe PDF** se guarda en *Descargas › Lunita* y se puede **enviar por WhatsApp** directo.
- El **respaldo** también se guarda en *Descargas › Lunita*. Para pasar tus datos a otro celular: Ajustes → Restaurar.
- El botón **Atrás** del celular funciona dentro de la app.
- La barra de arriba cambia de color con tu tema (rosa, lavanda, durazno, fresa, menta) y con el fondo de día, de tarde o de noche.

## Otra opción: Android Studio

Abre esta carpeta en Android Studio (gratis) y usa **Build → Build APK(s)**. En este caso, el PDF necesita internet la primera vez.
