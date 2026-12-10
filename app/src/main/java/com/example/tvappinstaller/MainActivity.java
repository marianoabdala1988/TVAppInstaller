package com.example.tvappinstaller;
// por aca estuvo cline
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.provider.OpenableColumns;
import android.text.InputFilter;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatDelegate;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.drawerlayout.widget.DrawerLayout;

import com.google.android.material.navigation.NavigationView;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class MainActivity extends AppCompatActivity {
    private static final int REQUEST_SELECT_APK = 401;
    private static final String PREFERENCES_NAME = "tv_app_installer";
    private static final String PREFERENCE_DARK_MODE = "dark_mode";
    private static final Pattern PACKAGE_NAME =
            Pattern.compile("[A-Za-z0-9_]+(?:\\.[A-Za-z0-9_]+)+");
    private static final Pattern HOME_COMPONENT =
            Pattern.compile("[A-Za-z0-9_]+(?:\\.[A-Za-z0-9_]+)+/(?:\\.?[A-Za-z0-9_.$]+)");

    private enum Screen {
        CONNECTION,
        MENU,
        INSTALL,
        APPS,
        LAUNCHERS
    }

    private FrameLayout screenHost;
    private ScrollView logScrollView;
    private TextView tvTerminalLog;
    private DrawerLayout drawerLayout;
    private NavigationView navigationView;
    private AdbRunner adbRunner;
    private Screen currentScreen;
    private String savedIp = "";
    private String savedPort = "5555";
    private String connectedDevice;
    private boolean busy;
    private boolean darkModeEnabled;
    private Uri selectedApkUri;
    private String selectedApkName;
    private String installStatus = "";
    private final Set<String> packageNames = new LinkedHashSet<>();
    private final Set<String> selectedPackages = new LinkedHashSet<>();
    private final List<String> launcherComponents = new ArrayList<>();
    private String selectedLauncherComponent;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        SharedPreferences preferences = getSharedPreferences(PREFERENCES_NAME, MODE_PRIVATE);
        darkModeEnabled = preferences.getBoolean(PREFERENCE_DARK_MODE, true);
        AppCompatDelegate.setDefaultNightMode(darkModeEnabled
                ? AppCompatDelegate.MODE_NIGHT_YES
                : AppCompatDelegate.MODE_NIGHT_NO);
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        screenHost = findViewById(R.id.screenHost);
        logScrollView = findViewById(R.id.logScrollView);
        tvTerminalLog = findViewById(R.id.tvTerminalLog);
        drawerLayout = findViewById(R.id.drawer_layout);
        navigationView = findViewById(R.id.nav_view);
        configureNavigationDrawer();
        adbRunner = new AdbRunner(this);
        showConnectionScreen();
        appendLog("Ingresa la IP de una TV con depuración ADB TCP habilitada.");
        appendLog("Acepta en la TV el aviso de autorización RSA cuando aparezca.");
    }

    private void configureNavigationDrawer() {
        Button btnMenu = findViewById(R.id.btnMenu);
        btnMenu.setOnClickListener(v -> drawerLayout.openDrawer(Gravity.START));
        updateConsoleMenuItemTitle();
        updateThemeMenuItemTitle();

        navigationView.setNavigationItemSelectedListener(item -> {
            int itemId = item.getItemId();
            if (itemId == R.id.toggle_theme) {
                toggleTheme();
            } else if (itemId == R.id.toggle_bottom_console) {
                boolean showConsole = logScrollView.getVisibility() != View.VISIBLE;
                logScrollView.setVisibility(showConsole ? View.VISIBLE : View.GONE);
                item.setTitle(showConsole ? "Ocultar consola" : "Mostrar consola");
            } else if (itemId == R.id.help) {
                showHelpDialog();
            } else {
                return false;
            }

            drawerLayout.closeDrawer(Gravity.START);
            return true;
        });
    }

    private void updateThemeMenuItemTitle() {
        navigationView.getMenu().findItem(R.id.toggle_theme).setTitle(
                darkModeEnabled ? "Cambiar a modo claro" : "Cambiar a modo oscuro");
    }

    private void toggleTheme() {
        darkModeEnabled = !darkModeEnabled;
        getSharedPreferences(PREFERENCES_NAME, MODE_PRIVATE)
                .edit()
                .putBoolean(PREFERENCE_DARK_MODE, darkModeEnabled)
                .apply();
        updateThemeMenuItemTitle();
        AppCompatDelegate.setDefaultNightMode(darkModeEnabled
                ? AppCompatDelegate.MODE_NIGHT_YES
                : AppCompatDelegate.MODE_NIGHT_NO);
    }

    private void updateConsoleMenuItemTitle() {
        navigationView.getMenu().findItem(R.id.toggle_bottom_console).setTitle(
                logScrollView.getVisibility() == View.VISIBLE
                        ? "Ocultar consola"
                        : "Mostrar consola");
    }

    private void showHelpDialog() {
        new AlertDialog.Builder(this)
                .setTitle("Ayuda")
                .setMessage("Habilita la depuración ADB por red en la TV y autoriza la clave "
                        + "RSA cuando se solicite. Después podrás instalar APK, administrar "
                        + "aplicaciones y elegir el launcher. La consola muestra la salida ADB.")
                .setPositiveButton("Cerrar", null)
                .show();
    }

    private void showConnectionScreen() {
        showScreen(R.layout.screen_connection, Screen.CONNECTION);
        EditText etIp = screenHost.findViewById(R.id.etIp);
        EditText etPort = screenHost.findViewById(R.id.etPort);
        Button btnConnectionToggle = screenHost.findViewById(R.id.btnConnectionToggle);
        etIp.setFilters(new InputFilter[] {
                new InputFilter.LengthFilter(15),
                ConnectionInputValidator.ipv4Filter()
        });
        etIp.setText(savedIp);
        etPort.setText(savedPort.isEmpty() ? "5555" : savedPort);
        btnConnectionToggle.setText(connectedDevice == null ? "Conectar" : "Desconectar");
        btnConnectionToggle.setOnClickListener(v -> {
            if (connectedDevice == null) {
                connect();
            } else {
                disconnect();
            }
        });
        setBusy(busy);
    }

    private void showMenuScreen() {
        if (connectedDevice == null) {
            showConnectionScreen();
            return;
        }
        showScreen(R.layout.screen_menu, Screen.MENU);
        TextView tvMenuDevice = screenHost.findViewById(R.id.tvMenuDevice);
        tvMenuDevice.setText(connectedDevice);

        screenHost.findViewById(R.id.btnBackToConnection).setOnClickListener(v -> showConnectionScreen());
        screenHost.findViewById(R.id.btnOpenInstall).setOnClickListener(v -> showInstallScreen());
        screenHost.findViewById(R.id.btnOpenApps).setOnClickListener(v -> showAppsScreen());
        screenHost.findViewById(R.id.btnOpenLaunchers).setOnClickListener(v -> showLaunchersScreen());
        setBusy(busy);
    }

    private void showInstallScreen() {
        showScreen(R.layout.screen_install, Screen.INSTALL);
        screenHost.findViewById(R.id.btnBack).setOnClickListener(v -> showMenuScreen());
        screenHost.findViewById(R.id.btnChooseApk).setOnClickListener(v -> selectApk());
        screenHost.findViewById(R.id.btnInstallSelectedApk).setOnClickListener(v -> installSelectedApk());
        updateInstallScreen();
        setBusy(busy);
    }

    private void showAppsScreen() {
        showScreen(R.layout.screen_apps, Screen.APPS);
        screenHost.findViewById(R.id.btnBack).setOnClickListener(v -> showMenuScreen());
        screenHost.findViewById(R.id.btnRefreshApps).setOnClickListener(v -> refreshApps());
        screenHost.findViewById(R.id.btnUninstall).setOnClickListener(v -> confirmUninstall());
        packageNames.clear();
        selectedPackages.clear();
        renderPackages("Consultando aplicaciones instaladas...");
        setBusy(true);
        refreshApps();
    }

    private void showLaunchersScreen() {
        showScreen(R.layout.screen_launchers, Screen.LAUNCHERS);
        screenHost.findViewById(R.id.btnBack).setOnClickListener(v -> showMenuScreen());
        screenHost.findViewById(R.id.btnRefreshLaunchers).setOnClickListener(v -> refreshLaunchers());
        screenHost.findViewById(R.id.btnSetDefaultLauncher).setOnClickListener(v -> confirmSetDefaultLauncher());
        launcherComponents.clear();
        selectedLauncherComponent = null;
        renderLaunchers("Buscando actividades HOME disponibles...");
        setBusy(true);
        refreshLaunchers();
    }

    private void showScreen(int layoutResource, Screen screen) {
        View screenView = LayoutInflater.from(this).inflate(layoutResource, screenHost, false);
        screenHost.removeAllViews();
        screenHost.addView(screenView);
        currentScreen = screen;
    }

    private void saveConnectionInputs() {
        if (currentScreen != Screen.CONNECTION || screenHost == null) {
            return;
        }
        EditText etIp = screenHost.findViewById(R.id.etIp);
        EditText etPort = screenHost.findViewById(R.id.etPort);
        if (etIp != null) {
            savedIp = etIp.getText().toString().trim();
        }
        if (etPort != null) {
            String value = etPort.getText().toString().trim();
            savedPort = value.isEmpty() ? "5555" : value;
        }
    }

    private void connect() {
        saveConnectionInputs();
        String ip = savedIp;
        if (!ConnectionInputValidator.isValidIpv4(ip)) {
            appendLog("Error: ingresa una dirección IPv4 válida.");
            return;
        }

        int port;
        try {
            port = savedPort.trim().isEmpty() ? 5555 : Integer.parseInt(savedPort.trim());
        } catch (NumberFormatException e) {
            appendLog("Error: el puerto debe ser un número entre 1 y 65535.");
            return;
        }
        if (port < 1 || port > 65535) {
            appendLog("Error: el puerto debe estar entre 1 y 65535.");
            return;
        }
        savedPort = String.valueOf(port);

        String endpoint = ip + ":" + port;
        appendLog("Solicitando conexión ADB con " + endpoint + ".");
        setBusy(true);
        adbRunner.connect(ip, port, new LoggingAdbCallback() {
            @Override
            public void onComplete(AdbRunner.CommandResult result) {
                if (result.exitCode == 0) {
                    connectedDevice = endpoint;
                    appendLog("Conexión ADB lista: " + connectedDevice);
                    setBusy(false);
                    showMenuScreen();
                } else {
                    connectedDevice = null;
                    appendLog("No se confirmó la conexión ADB.");
                    setBusy(false);
                    showConnectionScreen();
                }
            }

            @Override
            public void onFailure(String message) {
                connectedDevice = null;
                appendLog("Error: " + message);
                setBusy(false);
                showConnectionScreen();
            }
        });
    }

    private void disconnect() {
        appendLog("Desconectando de " + connectedDevice + "...");
        setBusy(true);
        adbRunner.disconnect(new LoggingAdbCallback() {
            @Override
            public void onComplete(AdbRunner.CommandResult result) {
                connectedDevice = null;
                packageNames.clear();
                selectedPackages.clear();
                launcherComponents.clear();
                selectedLauncherComponent = null;
                appendLog("Dispositivo desconectado.");
                setBusy(false);
                showConnectionScreen();
            }

            @Override
            public void onFailure(String message) {
                connectedDevice = null;
                appendLog("Error al desconectar: " + message);
                setBusy(false);
                showConnectionScreen();
            }
        });
    }

    private void selectApk() {
        if (connectedDevice == null) {
            appendLog("Error: conecta primero una TV autorizada.");
            return;
        }

        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("application/vnd.android.package-archive");
        try {
            startActivityForResult(intent, REQUEST_SELECT_APK);
        } catch (ActivityNotFoundException e) {
            appendLog("No hay un explorador de archivos disponible para seleccionar un APK.");
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != REQUEST_SELECT_APK) {
            return;
        }
        if (resultCode != RESULT_OK || data == null || data.getData() == null) {
            appendLog("Selección de APK cancelada.");
            return;
        }

        selectedApkUri = data.getData();
        selectedApkName = getDisplayName(selectedApkUri);
        installStatus = "APK seleccionado. Pulsa «Instalar en la TV».";
        updateInstallScreen();
    }

    private void installSelectedApk() {
        if (selectedApkUri == null || connectedDevice == null) {
            appendLog("Selecciona un APK y conecta una TV antes de instalar.");
            return;
        }

        installStatus = "Instalando en " + connectedDevice + "...";
        updateInstallScreen();
        setBusy(true);
        adbRunner.installApk(selectedApkUri, new LoggingAdbCallback() {
            @Override
            public void onComplete(AdbRunner.CommandResult result) {
                installStatus = "APK instalado correctamente.";
                appendLog("Instalación completada en " + connectedDevice + ".");
                setBusy(false);
                updateInstallScreen();
            }

            @Override
            public void onFailure(String message) {
                installStatus = "No se pudo instalar el APK.";
                appendLog("Error: " + message);
                setBusy(false);
                updateInstallScreen();
            }
        });
    }

    private void updateInstallScreen() {
        if (currentScreen != Screen.INSTALL) {
            return;
        }
        TextView tvSelectedApk = screenHost.findViewById(R.id.tvSelectedApk);
        TextView tvInstallStatus = screenHost.findViewById(R.id.tvInstallStatus);
        Button btnInstall = screenHost.findViewById(R.id.btnInstallSelectedApk);
        tvSelectedApk.setText(selectedApkName == null ? "Ningún APK seleccionado" : selectedApkName);
        tvInstallStatus.setText(installStatus);
        btnInstall.setEnabled(!busy && selectedApkUri != null && connectedDevice != null);
    }

    private void refreshApps() {
        if (connectedDevice == null) {
            appendLog("Error: conecta primero una TV.");
            return;
        }

        TextView status = screenHost.findViewById(R.id.tvAppsStatus);
        if (status != null) {
            status.setText("Consultando aplicaciones instaladas...");
        }
        setBusy(true);
        adbRunner.listThirdPartyPackages(new LoggingAdbCallback() {
            @Override
            public void onComplete(AdbRunner.CommandResult result) {
                if (result.exitCode != 0) {
                    renderPackages("No se pudieron listar las apps.");
                    appendLog("El comando terminó con código " + result.exitCode + ".");
                    setBusy(false);
                    return;
                }

                packageNames.clear();
                packageNames.addAll(parsePackages(result.stdout));
                selectedPackages.clear();
                String message = packageNames.isEmpty()
                        ? "No se encontraron paquetes de terceros."
                        : packageNames.size() + " app(s). Marca las que quieras desinstalar.";
                renderPackages(message);
                setBusy(false);
            }

            @Override
            public void onFailure(String message) {
                renderPackages("No se pudieron listar las apps.");
                appendLog("Error: " + message);
                setBusy(false);
            }
        });
    }

    private void renderPackages(String statusText) {
        if (currentScreen != Screen.APPS) {
            return;
        }
        TextView status = screenHost.findViewById(R.id.tvAppsStatus);
        LinearLayout container = screenHost.findViewById(R.id.packagesContainer);
        status.setText(statusText);
        container.removeAllViews();

        for (String packageName : packageNames) {
            CheckBox checkBox = new CheckBox(this);
            checkBox.setText(packageName);
            checkBox.setTextColor(ContextCompat.getColor(this, R.color.colorTextPrimary));
            checkBox.setChecked(selectedPackages.contains(packageName));
            checkBox.setOnCheckedChangeListener((buttonView, isChecked) -> {
                if (isChecked) {
                    selectedPackages.add(packageName);
                } else {
                    selectedPackages.remove(packageName);
                }
                updateAppsButtons();
            });
            container.addView(checkBox);
        }
        updateAppsButtons();
    }

    private void updateAppsButtons() {
        if (currentScreen != Screen.APPS) {
            return;
        }
        Button btnUninstall = screenHost.findViewById(R.id.btnUninstall);
        btnUninstall.setEnabled(!busy && connectedDevice != null && !selectedPackages.isEmpty());
    }

    private void confirmUninstall() {
        if (connectedDevice == null || selectedPackages.isEmpty()) {
            appendLog("Selecciona al menos una app de un dispositivo conectado.");
            return;
        }

        List<String> packagesToRemove = new ArrayList<>(selectedPackages);
        String message = packagesToRemove.size() == 1
                ? "¿Desinstalar " + packagesToRemove.get(0) + " de " + connectedDevice + "?"
                : "¿Desinstalar " + packagesToRemove.size() + " apps de " + connectedDevice + "?";
        new AlertDialog.Builder(this)
                .setTitle("Confirmar desinstalación")
                .setMessage(message)
                .setNegativeButton("Cancelar", null)
                .setPositiveButton("Desinstalar", (dialog, which) -> uninstallNext(packagesToRemove, 0))
                .show();
    }

    private void uninstallNext(List<String> packagesToRemove, int index) {
        if (index >= packagesToRemove.size()) {
            appendLog("Operación de desinstalación finalizada.");
            refreshApps();
            return;
        }

        String packageName = packagesToRemove.get(index);
        if (index == 0) {
            setBusy(true);
        }
        adbRunner.uninstallPackage(packageName, new LoggingAdbCallback() {
            @Override
            public void onComplete(AdbRunner.CommandResult result) {
                if (result.exitCode == 0 && result.stdout.contains("Success")) {
                    appendLog("Desinstalación confirmada: " + packageName);
                } else {
                    appendLog("No se pudo confirmar la desinstalación de " + packageName + ".");
                }
                uninstallNext(packagesToRemove, index + 1);
            }

            @Override
            public void onFailure(String message) {
                appendLog("Error al desinstalar " + packageName + ": " + message);
                setBusy(false);
            }
        });
    }

    private void refreshLaunchers() {
        if (connectedDevice == null) {
            appendLog("Error: conecta primero una TV.");
            return;
        }

        renderLaunchers("Buscando actividades HOME disponibles...");
        setBusy(true);
        adbRunner.listHomeLaunchers(new LoggingAdbCallback() {
            @Override
            public void onComplete(AdbRunner.CommandResult result) {
                launcherComponents.clear();
                selectedLauncherComponent = null;
                if (result.exitCode == 0) {
                    launcherComponents.addAll(parseHomeComponents(result.stdout));
                }
                String message;
                if (result.exitCode != 0) {
                    message = "La TV no pudo consultar actividades HOME compatibles.";
                } else if (launcherComponents.isEmpty()) {
                    message = "No se encontraron launchers HOME disponibles.";
                } else {
                    message = launcherComponents.size() + " launcher(s). Selecciona uno.";
                }
                renderLaunchers(message);
                setBusy(false);
            }

            @Override
            public void onFailure(String message) {
                renderLaunchers("No se pudieron consultar los launchers.");
                appendLog("Error: " + message);
                setBusy(false);
            }
        });
    }

    private void renderLaunchers(String statusText) {
        if (currentScreen != Screen.LAUNCHERS) {
            return;
        }
        TextView status = screenHost.findViewById(R.id.tvLaunchersStatus);
        RadioGroup container = screenHost.findViewById(R.id.launcherContainer);
        status.setText(statusText);
        container.removeAllViews();

        for (String component : launcherComponents) {
            RadioButton radioButton = new RadioButton(this);
            radioButton.setId(View.generateViewId());
            radioButton.setText(component);
            radioButton.setTextColor(ContextCompat.getColor(this, R.color.colorTextPrimary));
            radioButton.setChecked(component.equals(selectedLauncherComponent));
            container.addView(radioButton);
            radioButton.setOnClickListener(v -> {
                selectedLauncherComponent = component;
                updateLauncherButtons();
            });
        }
        updateLauncherButtons();
    }

    private void updateLauncherButtons() {
        if (currentScreen != Screen.LAUNCHERS) {
            return;
        }
        Button btnSetDefault = screenHost.findViewById(R.id.btnSetDefaultLauncher);
        btnSetDefault.setEnabled(!busy && connectedDevice != null && selectedLauncherComponent != null);
    }

    private void confirmSetDefaultLauncher() {
        if (selectedLauncherComponent == null || connectedDevice == null) {
            appendLog("Selecciona un launcher de la lista.");
            return;
        }

        new AlertDialog.Builder(this)
                .setTitle("Cambiar launcher predeterminado")
                .setMessage("¿Establecer " + selectedLauncherComponent + " como pantalla de inicio de la TV?")
                .setNegativeButton("Cancelar", null)
                .setPositiveButton("Establecer", (dialog, which) -> setDefaultLauncher())
                .show();
    }

    private void setDefaultLauncher() {
        setBusy(true);
        adbRunner.setDefaultHomeLauncher(selectedLauncherComponent, new LoggingAdbCallback() {
            @Override
            public void onComplete(AdbRunner.CommandResult result) {
                if (result.exitCode == 0) {
                    appendLog("Launcher HOME establecido: " + selectedLauncherComponent);
                    renderLaunchers("Launcher predeterminado actualizado.");
                } else {
                    appendLog("La TV no confirmó el cambio de launcher.");
                    renderLaunchers("No se pudo cambiar el launcher predeterminado.");
                }
                setBusy(false);
            }

            @Override
            public void onFailure(String message) {
                appendLog("Error: " + message);
                renderLaunchers("No se pudo cambiar el launcher predeterminado.");
                setBusy(false);
            }
        });
    }

    private void setBusy(boolean busy) {
        this.busy = busy;
        setEnabled(R.id.btnConnectionToggle, !busy);
        setEnabled(R.id.etIp, !busy);
        setEnabled(R.id.etPort, !busy);
        setEnabled(R.id.btnBack, !busy);
        setEnabled(R.id.btnBackToConnection, !busy);
        setEnabled(R.id.btnOpenInstall, !busy);
        setEnabled(R.id.btnOpenApps, !busy);
        setEnabled(R.id.btnOpenLaunchers, !busy);
        setEnabled(R.id.btnChooseApk, !busy);
        setEnabled(R.id.btnInstallSelectedApk,
                !busy && selectedApkUri != null && connectedDevice != null);
        setEnabled(R.id.btnRefreshApps, !busy);
        setEnabled(R.id.btnUninstall,
                !busy && connectedDevice != null && !selectedPackages.isEmpty());
        setEnabled(R.id.btnRefreshLaunchers, !busy);
        setEnabled(R.id.btnSetDefaultLauncher,
                !busy && connectedDevice != null && selectedLauncherComponent != null);
    }

    private void setEnabled(int id, boolean enabled) {
        View view = screenHost.findViewById(id);
        if (view != null) {
            view.setEnabled(enabled);
        }
    }

    private void appendCommandOutput(boolean isError, String line) {
        appendLog((isError ? "stderr: " : "stdout: ") + line);
    }

    private abstract class LoggingAdbCallback implements AdbRunner.Callback {
        @Override
        public final void onOutput(boolean isError, String line) {
            appendCommandOutput(isError, line);
        }
    }

    private void appendLog(String message) {
        tvTerminalLog.append(message + "\n");
        logScrollView.post(() -> logScrollView.fullScroll(ScrollView.FOCUS_DOWN));
    }

    private String getDisplayName(Uri uri) {
        try (Cursor cursor = getContentResolver().query(
                uri, new String[] {OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (cursor != null && cursor.moveToFirst()) {
                int column = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                if (column >= 0) {
                    String name = cursor.getString(column);
                    if (name != null) {
                        return name;
                    }
                }
            }
        }
        String segment = uri.getLastPathSegment();
        return segment == null ? "archivo.apk" : segment;
    }

    private static Set<String> parsePackages(String output) {
        Set<String> packages = new LinkedHashSet<>();
        for (String line : output.split("\\r?\\n")) {
            String trimmed = line.trim();
            if (!trimmed.startsWith("package:")) {
                continue;
            }
            String packageName = trimmed.substring("package:".length()).trim();
            if (PACKAGE_NAME.matcher(packageName).matches()) {
                packages.add(packageName);
            }
        }
        return packages;
    }

    private static Set<String> parseHomeComponents(String output) {
        Set<String> components = new LinkedHashSet<>();
        Matcher matcher = HOME_COMPONENT.matcher(output);
        while (matcher.find()) {
            components.add(matcher.group());
        }
        return components;
    }

    @Override
    public void onBackPressed() {
        if (busy) {
            return;
        }
        if (drawerLayout != null && drawerLayout.isDrawerOpen(Gravity.START)) {
            drawerLayout.closeDrawer(Gravity.START);
            return;
        }
        // Lógica de navegación mejorada para manejar el regreso desde cualquier vista secundaria
        if (currentScreen == Screen.MENU || currentScreen == Screen.CONNECTION) {
            showConnectionScreen(); // Volver al estado inicial o conexión
        } else if (currentScreen == Screen.INSTALL
                || currentScreen == Screen.APPS
                || currentScreen == Screen.LAUNCHERS) {
            showMenuScreen(); // Volver al menú principal
        } else {
            super.onBackPressed();
        }
    }

    @Override
    protected void onDestroy() {
        if (adbRunner != null) {
            adbRunner.close();
        }
        super.onDestroy();
    }

}
