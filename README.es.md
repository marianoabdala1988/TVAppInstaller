# TVAppInstaller

TVAppInstaller conecta un teléfono Android con un Android TV o TV Box a través de ADB mediante la red local. Permite instalar APK, administrar aplicaciones y seleccionar el launcher principal del televisor. Se comunica directamente mediante ADB implementado en Java, por lo que no ejecuta `adb.exe` ni requiere tener Platform-Tools instalado en el teléfono.

[English](README.md) | [Español](README.es.md)

## Características

- Conectar y desconectar de un televisor mediante su dirección IP y puerto ADB (`5555` por defecto).
- Instalar archivos APK seleccionados mediante el explorador de archivos de Android.
- Mostrar aplicaciones de terceros y desinstalar las seleccionadas previa confirmación.
- Detectar los launchers disponibles y solicitar al televisor que establezca uno como predeterminado.
- Consultar el estado de las operaciones y sus resultados en el registro persistente de la aplicación.
- Utilizar pantallas independientes para la conexión, instalación, administración de aplicaciones y launchers.

## Requisitos y compatibilidad

- El teléfono que ejecuta la aplicación debe utilizar Android **5.0 (API 21) o superior** (`minSdk 21`).
- El televisor debe permitir **ADB clásico mediante TCP**, ser accesible desde la red y aceptar la clave RSA de la aplicación.
- El teléfono y el televisor deben poder comunicarse a través del puerto seleccionado.
- Los comandos disponibles varían según la versión de Android y el fabricante, por lo que la administración de launchers y la instalación de APK pueden comportarse de manera diferente según el modelo.

**No es compatible con el emparejamiento mediante Wireless Debugging.** Esta aplicación utiliza ADB clásico mediante TCP, generalmente en el puerto `5555`. No permite emparejar dispositivos mediante el código o código QR del sistema moderno de Depuración inalámbrica.

## Habilitar las opciones de desarrollador y ADB en el televisor

Los nombres de las opciones pueden variar según la versión de Android TV y el fabricante. Estos son los pasos habituales:

1. Abrí **Configuración** y entrá en **Preferencias del dispositivo** (o **Sistema**) > **Información**.
2. Buscá **Compilación** o **Número de compilación** y presioná **Seleccionar/OK** siete veces, hasta que el televisor indique que las opciones de desarrollador están habilitadas.
3. Volvé a Configuración y abrí **Opciones de desarrollador**.
4. Habilitá la opción que permite utilizar **ADB a través de la red**. Puede aparecer como **Depuración ADB**, **Depuración de red** o **Depuración mediante red**. El nombre exacto depende del televisor.
5. Si el televisor solamente ofrece **Depuración inalámbrica (Wireless Debugging)** con código de emparejamiento o código QR, esta aplicación no puede conectarse mediante ese modo. Habilitar las opciones de desarrollador o la depuración USB por sí solas no garantiza que ADB clásico mediante TCP esté disponible.
6. Buscá la dirección IP del televisor en la configuración de red. Mantené el puerto en `5555`, salvo que el televisor indique uno diferente.
7. Conectá el teléfono y el televisor a una red que permita la comunicación entre ambos dispositivos.

Si no encontrás una opción para habilitar ADB clásico mediante TCP, consultá las instrucciones correspondientes al modelo de tu televisor. La aplicación no puede habilitar ADB remotamente.

## Primera conexión

1. Abrí TVAppInstaller e ingresá la dirección IP del televisor y el puerto ADB.
2. Presioná **Conectar**.
3. Aceptá la solicitud de autorización RSA que aparecerá en el televisor. La aplicación no podrá conectarse hasta que la autorices.
4. Seleccioná **Instalar APK**, **Aplicaciones** o **Launchers** desde el menú. La aplicación solicita confirmación antes de desinstalar una aplicación o modificar el launcher predeterminado.

Si no logra conectarse, verificá la dirección IP, el puerto, la conexión de red y la configuración de ADB mediante TCP. También comprobá si aparece la solicitud de autorización en el televisor.

## Cómo funciona ADB dentro de la aplicación

`AdbRunner` utiliza **AdbLib** para establecer una conexión directa con el televisor. La aplicación almacena sus claves RSA en su almacenamiento privado y utiliza la conexión autorizada para listar o desinstalar aplicaciones de terceros, instalar un APK seleccionado y consultar o modificar el launcher principal.

Durante la instalación, el APK se copia temporalmente al televisor y la aplicación intenta eliminar el archivo temporal una vez finalizada la operación.

Las líneas `adb ...` que aparecen en el registro son representaciones legibles de las operaciones realizadas; no son comandos ejecutados mediante un programa ADB externo.

## Privacidad y uso seguro

- La aplicación se conecta únicamente a la dirección que ingresás; no escanea la red en busca de dispositivos.
- El televisor debe autorizar la clave RSA. La aplicación no omite ni evita este mecanismo de autorización.
- El APK seleccionado se almacena temporalmente durante la transferencia y la aplicación intenta eliminar las copias temporales posteriormente.
- Utilizá la aplicación únicamente con televisores que estés autorizado a administrar. Revisá y confirmá cada desinstalación o modificación del launcher.

## Compilar desde el código fuente

En Windows, instalá Android SDK y ejecutá el siguiente comando desde la raíz del proyecto:

```powershell
.\gradlew.bat :app:assembleDebug --console=plain
```
