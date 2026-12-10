package com.example.tvappinstaller;

import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.provider.OpenableColumns;
import android.util.Base64;
import android.util.Log;

import com.tananaev.adblib.AdbAuthenticationFailedException;
import com.tananaev.adblib.AdbBase64;
import com.tananaev.adblib.AdbConnection;
import com.tananaev.adblib.AdbCrypto;
import com.tananaev.adblib.AdbStream;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.security.NoSuchAlgorithmException;
import java.security.spec.InvalidKeySpecException;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;
import java.util.zip.ZipFile;

public final class AdbRunner {
    private static final String TAG = "AdbRunner";
    private static final Pattern PACKAGE_NAME =
            Pattern.compile("[A-Za-z0-9_]+(?:\\.[A-Za-z0-9_]+)+");
    private static final Pattern HOME_COMPONENT =
            Pattern.compile("[A-Za-z0-9_]+(?:\\.[A-Za-z0-9_]+)+/(?:\\.?[A-Za-z0-9_.$]+)");

    public interface Callback {
        void onOutput(boolean isError, String line);
        void onComplete(CommandResult result);
        void onFailure(String message);
    }

    public static final class CommandResult {
        public final int exitCode;
        public final String stdout;
        public final String stderr;

        CommandResult(int exitCode, String stdout, String stderr) {
            this.exitCode = exitCode;
            this.stdout = stdout;
            this.stderr = stderr;
        }
    }

    private final Context context;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private volatile Socket socket;
    private AdbConnection connection;

    public AdbRunner(Context context) {
        this.context = context.getApplicationContext();
    }

    public void connect(String host, int port, Callback callback) {
        executor.execute(() -> {
            String endpoint = host + ":" + port;
            postOutput(callback, false, "$ adb connect " + endpoint);
            postOutput(callback, false,
                    "Conectando por ADB TCP clÃ¡sico. Si aparece el aviso de clave, acÃ©ptalo en la TV.");

            try {
                closeCurrentConnection();

                Socket newSocket = new Socket();
                socket = newSocket;
                newSocket.connect(new InetSocketAddress(host, port), 10000);

                AdbConnection newConnection = AdbConnection.create(newSocket, loadOrCreateKeyPair());
                boolean connected = newConnection.connect(30, TimeUnit.SECONDS, false);
                if (!connected) {
                    newConnection.close();
                    socket = null;
                    throw new IOException(
                            "No se recibiÃ³ autorizaciÃ³n ADB. Comprueba la depuraciÃ³n de red "
                                    + "y acepta la clave RSA en la TV.");
                }

                connection = newConnection;
                String message = "connected to " + endpoint;
                postOutput(callback, false, message);
                postComplete(callback, new CommandResult(0, message, ""));
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                closeAfterFailure();
                postFailure(callback, "La conexiÃ³n ADB fue interrumpida.");
            } catch (IOException | NoSuchAlgorithmException | InvalidKeySpecException
                     | AdbAuthenticationFailedException e) {
                closeAfterFailure();
                postFailure(callback, "No se pudo conectar por ADB: " + e.getMessage());
            }
        });
    }

    public void disconnect(Callback callback) {
        executor.execute(() -> {
            String endpoint = currentEndpoint();
            postOutput(callback, false, "$ adb disconnect " + endpoint);
            try {
                closeCurrentConnection();
                postOutput(callback, false, "ADB socket cerrado.");
                postComplete(callback, new CommandResult(0, "disconnected from " + endpoint, ""));
            } catch (IOException e) {
                closeAfterFailure();
                postFailure(callback, "No se pudo cerrar la conexiÃ³n ADB: " + e.getMessage());
            }
        });
    }

    public void listThirdPartyPackages(Callback callback) {
        runShellCommand(
                "pm list packages -3",
                "adb -s " + currentEndpoint() + " shell pm list packages -3",
                callback);
    }

    public void uninstallPackage(String packageName, Callback callback) {
        if (!PACKAGE_NAME.matcher(packageName).matches()) {
            postFailure(callback, "Nombre de paquete no vÃ¡lido.");
            return;
        }

        runShellCommand(
                "pm uninstall " + packageName,
                "adb -s " + currentEndpoint() + " uninstall " + packageName,
                callback);
    }

    public void listHomeLaunchers(Callback callback) {
        executor.execute(() -> {
            String endpoint = currentEndpoint();
            if (connection == null) {
                postFailure(callback, "No hay una conexiÃ³n ADB autorizada. Conecta primero la TV.");
                return;
            }

            String queryArguments = "--brief --components --user 0 "
                    + "-a android.intent.action.MAIN -c android.intent.category.HOME";
            String command = "cmd package query-activities " + queryArguments;
            postOutput(callback, false, "$ adb -s " + endpoint + " shell " + command);
            try {
                String output = executeShell(command);
                if (isUnsupportedCommand(output)) {
                    command = "pm query-activities " + queryArguments;
                    postOutput(callback, false, "$ adb -s " + endpoint + " shell " + command);
                    output = executeShell(command);
                }
                postLines(callback, output);
                int exitCode = isShellError(output) ? 1 : 0;
                postComplete(callback, new CommandResult(exitCode, output, ""));
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                closeAfterFailure();
                postFailure(callback, "La consulta de launchers fue interrumpida.");
            } catch (IOException e) {
                closeAfterFailure();
                postFailure(callback, "No se pudieron consultar los launchers: " + e.getMessage());
            }
        });
    }

    public void setDefaultHomeLauncher(String component, Callback callback) {
        if (!HOME_COMPONENT.matcher(component).matches()) {
            postFailure(callback, "Componente de launcher no vÃ¡lido.");
            return;
        }

        executor.execute(() -> {
            String endpoint = currentEndpoint();
            if (connection == null) {
                postFailure(callback, "No hay una conexiÃ³n ADB autorizada. Conecta primero la TV.");
                return;
            }

            String command = "cmd package set-home-activity --user 0 " + component;
            postOutput(callback, false, "$ adb -s " + endpoint + " shell " + command);
            try {
                String output = executeShell(command);
                if (isUnsupportedCommand(output)) {
                    command = "pm set-home-activity " + component;
                    postOutput(callback, false, "$ adb -s " + endpoint + " shell " + command);
                    output = executeShell(command);
                }
                postLines(callback, output);
                int exitCode = isShellError(output) ? 1 : 0;
                postComplete(callback, new CommandResult(exitCode, output, ""));
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                closeAfterFailure();
                postFailure(callback, "El cambio de launcher fue interrumpido.");
            } catch (IOException e) {
                closeAfterFailure();
                postFailure(callback, "No se pudo cambiar el launcher: " + e.getMessage());
            }
        });
    }

    public void installApk(Uri apkUri, Callback callback) {
        executor.execute(() -> {
            File localApk = null;
            String remotePath = null;
            String installOutput = "";
            String failure = null;
            String endpoint = currentEndpoint();

            postOutput(callback, false, "$ adb -s " + endpoint + " install -r <APK seleccionado>");
            if (connection == null) {
                postFailure(callback, "No hay una conexiÃ³n ADB autorizada. Conecta primero la TV.");
                return;
            }

            try {
                postOutput(callback, false, "Archivo seleccionado: " + getDisplayName(apkUri));
                localApk = copyApkToCache(apkUri);
                verifyApk(localApk);
                remotePath = "/data/local/tmp/tvappinstaller-" + UUID.randomUUID() + ".apk";

                postOutput(callback, false, "Copiando APK a " + remotePath + "...");
                pushFile(localApk, remotePath);

                String installCommand = "pm install -r " + remotePath;
                postOutput(callback, false, "$ adb -s " + endpoint + " shell " + installCommand);
                installOutput = executeShell(installCommand);
                postLines(callback, installOutput);
                if (!installOutput.trim().startsWith("Success")) {
                    failure = "La TV no confirmÃ³ la instalaciÃ³n: "
                            + (installOutput.trim().isEmpty() ? "sin respuesta" : installOutput.trim());
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                failure = "La instalaciÃ³n fue interrumpida.";
            } catch (IOException e) {
                failure = "No se pudo instalar el APK: " + e.getMessage();
            } catch (SecurityException e) {
                failure = "Android no permitiÃ³ leer el APK seleccionado: " + e.getMessage();
            } finally {
                if (remotePath != null && connection != null && !Thread.currentThread().isInterrupted()) {
                    try {
                        String cleanupCommand = "rm -f " + remotePath;
                        postOutput(callback, false, "$ adb -s " + endpoint + " shell " + cleanupCommand);
                        String cleanupOutput = executeShell(cleanupCommand);
                        postLines(callback, cleanupOutput);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        if (failure == null) {
                            failure = "La limpieza del APK remoto fue interrumpida.";
                        }
                    } catch (IOException e) {
                        postOutput(callback, true, "No se pudo limpiar el APK temporal remoto: " + e.getMessage());
                        if (failure == null && !installOutput.contains("Success")) {
                            failure = "La instalaciÃ³n terminÃ³, pero no se pudo limpiar el APK temporal remoto.";
                        }
                        closeAfterFailure();
                    }
                }

                if (localApk != null && localApk.exists() && !localApk.delete()) {
                    postOutput(callback, true, "No se pudo borrar el APK temporal local: " + localApk.getName());
                }
            }

            if (failure != null) {
                postFailure(callback, failure);
            } else {
                postComplete(callback, new CommandResult(0, installOutput, ""));
            }
        });
    }

    public void close() {
        Socket activeSocket = socket;
        socket = null;
        if (activeSocket != null) {
            try {
                activeSocket.close();
            } catch (IOException e) {
                Log.w(TAG, "No se pudo cerrar el socket ADB.", e);
            }
        }
        executor.shutdownNow();
    }

    private void runShellCommand(String shellCommand, String displayCommand, Callback callback) {
        executor.execute(() -> {
            postOutput(callback, false, "$ " + displayCommand);
            if (connection == null) {
                postFailure(callback, "No hay una conexiÃ³n ADB autorizada. Conecta primero la TV.");
                return;
            }

            try {
                String output = executeShell(shellCommand);
                postLines(callback, output);
                int exitCode = isShellError(output) ? 1 : 0;
                postComplete(callback, new CommandResult(exitCode, output, ""));
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                closeAfterFailure();
                postFailure(callback, "El comando ADB fue interrumpido.");
            } catch (IOException e) {
                closeAfterFailure();
                postFailure(callback, "FallÃ³ el comando ADB: " + e.getMessage());
            }
        });
    }

    private File copyApkToCache(Uri apkUri) throws IOException {
        File localApk = File.createTempFile("tvappinstaller-", ".apk", context.getCacheDir());
        try {
            InputStream source = context.getContentResolver().openInputStream(apkUri);
            if (source == null) {
                throw new IOException("El explorador no pudo abrir el archivo seleccionado.");
            }

            try (InputStream input = source;
                 FileOutputStream output = new FileOutputStream(localApk)) {
                byte[] buffer = new byte[16 * 1024];
                int count;
                while ((count = input.read(buffer)) != -1) {
                    output.write(buffer, 0, count);
                }
            }
            return localApk;
        } catch (IOException e) {
            deleteTemporaryFile(localApk, "No se pudo borrar el archivo APK temporal incompleto.");
            throw e;
        } catch (SecurityException e) {
            deleteTemporaryFile(localApk, "No se pudo borrar el archivo APK temporal incompleto.");
            throw e;
        }
    }

    private static void deleteTemporaryFile(File file, String warning) {
        if (file.exists() && !file.delete()) {
            Log.w(TAG, warning);
        }
    }

    private static boolean isUnsupportedCommand(String output) {
        String normalized = output.toLowerCase(Locale.ROOT);
        return normalized.contains("unknown command")
                || normalized.contains("unknown option")
                || normalized.contains("not found")
                || normalized.contains("unknown subcommand");
    }

    private static boolean isShellError(String output) {
        String normalized = output.trim().toLowerCase(Locale.ROOT);
        return normalized.startsWith("failure")
                || normalized.startsWith("error:")
                || normalized.startsWith("exception")
                || normalized.startsWith("usage:");
    }

    private static void verifyApk(File apkFile) throws IOException {
        try (ZipFile zipFile = new ZipFile(apkFile)) {
            if (zipFile.getEntry("AndroidManifest.xml") == null) {
                throw new IOException("El archivo seleccionado no parece ser un APK vÃ¡lido.");
            }
        }
    }

    private void pushFile(File localFile, String remotePath)
            throws IOException, InterruptedException {
        AdbConnection activeConnection = connection;
        if (activeConnection == null) {
            throw new IOException("La conexiÃ³n ADB se cerrÃ³ antes de copiar el APK.");
        }

        AdbStream syncStream = activeConnection.open("sync:");
        try {
            int maxData = activeConnection.getMaxData();
            if (maxData <= 8) {
                throw new IOException("El dispositivo anunciÃ³ un tamaÃ±o de paquete ADB no vÃ¡lido.");
            }

            byte[] destination = (remotePath + "," + 0100644).getBytes(StandardCharsets.UTF_8);
            writeSyncFrame(syncStream, maxData, syncMessage("SEND", destination));

            int dataSize = maxData - 8;
            byte[] fileBuffer = new byte[dataSize];
            try (FileInputStream input = new FileInputStream(localFile)) {
                int count;
                while ((count = input.read(fileBuffer)) != -1) {
                    byte[] data = new byte[count];
                    System.arraycopy(fileBuffer, 0, data, 0, count);
                    writeSyncFrame(syncStream, maxData, syncMessage("DATA", data));
                }
            }

            ByteBuffer done = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN);
            done.put("DONE".getBytes(StandardCharsets.US_ASCII));
            done.putInt((int) (System.currentTimeMillis() / 1000L));
            writeSyncFrame(syncStream, maxData, done.array());

            String response = readSyncResponse(syncStream);
            if (!"OKAY".equals(response)) {
                throw new IOException(response);
            }
        } finally {
            syncStream.close();
        }
    }

    private static byte[] syncMessage(String id, byte[] data) {
        ByteBuffer message = ByteBuffer.allocate(8 + data.length).order(ByteOrder.LITTLE_ENDIAN);
        message.put(id.getBytes(StandardCharsets.US_ASCII));
        message.putInt(data.length);
        message.put(data);
        return message.array();
    }

    private static void writeSyncFrame(AdbStream stream, int maxData, byte[] frame)
            throws IOException, InterruptedException {
        for (int offset = 0; offset < frame.length; offset += maxData) {
            int count = Math.min(maxData, frame.length - offset);
            byte[] packet = new byte[count];
            System.arraycopy(frame, offset, packet, 0, count);
            stream.write(packet);
        }
    }

    private static String readSyncResponse(AdbStream stream) throws IOException, InterruptedException {
        SyncStreamReader reader = new SyncStreamReader(stream);
        String id = new String(reader.readExactly(4), StandardCharsets.US_ASCII);
        if ("OKAY".equals(id)) {
            return id;
        }
        if (!"FAIL".equals(id)) {
            throw new IOException("Respuesta ADB sync desconocida: " + id);
        }

        int messageLength = ByteBuffer.wrap(reader.readExactly(4))
                .order(ByteOrder.LITTLE_ENDIAN).getInt();
        if (messageLength < 0 || messageLength > 16 * 1024) {
            throw new IOException("La respuesta de error del dispositivo tiene un tamaÃ±o no vÃ¡lido.");
        }
        return new String(reader.readExactly(messageLength), StandardCharsets.UTF_8);
    }

    private static final class SyncStreamReader {
        private final AdbStream stream;
        private byte[] currentPacket = new byte[0];
        private int offset;

        SyncStreamReader(AdbStream stream) {
            this.stream = stream;
        }

        byte[] readExactly(int length) throws IOException, InterruptedException {
            byte[] result = new byte[length];
            int copied = 0;
            while (copied < length) {
                if (offset >= currentPacket.length) {
                    currentPacket = stream.read();
                    offset = 0;
                    if (currentPacket == null || currentPacket.length == 0) {
                        continue;
                    }
                }

                int count = Math.min(length - copied, currentPacket.length - offset);
                System.arraycopy(currentPacket, offset, result, copied, count);
                copied += count;
                offset += count;
            }
            return result;
        }
    }

    private String getDisplayName(Uri uri) {
        try (Cursor cursor = context.getContentResolver().query(
                uri, new String[] {OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (cursor != null && cursor.moveToFirst()) {
                int column = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                if (column >= 0) {
                    return cursor.getString(column);
                }
            }
        }
        String segment = uri.getLastPathSegment();
        return segment == null ? "archivo.apk" : segment;
    }

    private String executeShell(String command) throws IOException, InterruptedException {
        AdbStream stream = connection.open("shell:" + command);
        try {
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            while (!stream.isClosed()) {
                try {
                    byte[] data = stream.read();
                    if (data != null) {
                        output.write(data);
                    }
                } catch (IOException e) {
                    if (!stream.isClosed()) {
                        throw e;
                    }
                }
            }
            return new String(output.toByteArray(), StandardCharsets.UTF_8);
        } finally {
            stream.close();
        }
    }

    private AdbCrypto loadOrCreateKeyPair()
            throws IOException, NoSuchAlgorithmException, InvalidKeySpecException {
        File privateKey = new File(context.getFilesDir(), "adbkey");
        File publicKey = new File(context.getFilesDir(), "adbkey.pub");
        AdbBase64 base64 = data -> Base64.encodeToString(data, Base64.NO_WRAP);

        if (privateKey.isFile() && publicKey.isFile()) {
            return AdbCrypto.loadAdbKeyPair(base64, privateKey, publicKey);
        }

        AdbCrypto crypto = AdbCrypto.generateAdbKeyPair(base64);
        crypto.saveAdbKeyPair(privateKey, publicKey);
        return crypto;
    }

    private String currentEndpoint() {
        return socket == null ? "sin-dispositivo" : socket.getInetAddress().getHostAddress()
                + ":" + socket.getPort();
    }

    private void closeCurrentConnection() throws IOException {
        AdbConnection oldConnection = connection;
        connection = null;
        Socket oldSocket = socket;
        socket = null;

        if (oldConnection != null) {
            oldConnection.close();
        } else if (oldSocket != null) {
            oldSocket.close();
        }
    }

    private void closeAfterFailure() {
        try {
            closeCurrentConnection();
        } catch (IOException e) {
            Log.w(TAG, "No se pudo cerrar la conexiÃ³n ADB despuÃ©s del error.", e);
        }
    }

    private void postLines(Callback callback, String output) {
        if (output.isEmpty()) {
            return;
        }
        String[] lines = output.split("\\r?\\n");
        for (String line : lines) {
            postOutput(callback, false, line);
        }
    }

    private void postOutput(Callback callback, boolean isError, String line) {
        mainHandler.post(() -> callback.onOutput(isError, line));
    }

    private void postComplete(Callback callback, CommandResult result) {
        mainHandler.post(() -> callback.onComplete(result));
    }

    private void postFailure(Callback callback, String message) {
        mainHandler.post(() -> callback.onFailure(message));
    }
}
