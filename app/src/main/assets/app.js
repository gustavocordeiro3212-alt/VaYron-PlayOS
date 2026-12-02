const $ = (id) => document.getElementById(id);
const toast = $("toast");
let toastTimer;
let mirrorTimer = null;
function notify(message) {
  toast.textContent = message;
  toast.classList.add("show");
  clearTimeout(toastTimer);
  toastTimer = setTimeout(() => toast.classList.remove("show"), 2600);
}
function nativeAvailable() { return !!window.PlayOS; }

function refreshDeviceInfo() {
  if (!nativeAvailable()) return;
  try {
    const info = JSON.parse(PlayOS.deviceInfo());
    $("host-ip").textContent = info.ip || "—";
    $("host-pin").textContent = info.pin || "—";
    $("host-status").textContent = info.accessibility
      ? "Acessibilidade ativa. O controle remoto pode enviar gestos."
      : "Acessibilidade ainda desligada. Ative no botão acima para liberar gestos.";
    $("device-label").textContent = info.ip && info.ip !== "Sem Wi-Fi" ? info.ip : "Sem Wi-Fi";
  } catch (_) {}
}

function loadApps() {
  const list = $("app-list");
  if (!nativeAvailable()) {
    list.innerHTML = '<div class="empty">Abra no APK do PlayOS para listar os aplicativos deste aparelho.</div>';
    return;
  }
  try {
    const apps = JSON.parse(PlayOS.installedApps());
    if (!apps.length) {
      list.innerHTML = '<div class="empty">Nenhum aplicativo inicializável encontrado.</div>';
      return;
    }
    list.innerHTML = "";
    apps.forEach((app) => {
      const item = document.createElement("button");
      item.className = "app-item";
      const initial = document.createElement("span");
      initial.className = "app-icon";
      initial.textContent = app.name.trim().charAt(0).toUpperCase() || "A";
      const label = document.createElement("span");
      label.className = "app-name";
      label.textContent = app.name;
      const launch = document.createElement("span");
      launch.className = "app-launch";
      launch.textContent = "Abrir ↗";
      item.append(initial, label, launch);
      item.addEventListener("click", () => {
        const opened = PlayOS.launchApp(app.package);
        notify(opened ? "Abrindo " + app.name : "Não foi possível abrir " + app.name);
      });
      list.appendChild(item);
    });
  } catch (_) {
    list.innerHTML = '<div class="empty">Não foi possível carregar a biblioteca.</div>';
  }
}

$("refresh-apps").addEventListener("click", loadApps);
$("start-host").addEventListener("click", () => {
  if (!nativeAvailable()) return notify("Disponível no APK instalado.");
  try {
    const result = JSON.parse(PlayOS.startHost());
    if (!result.ok) return notify("Não foi possível iniciar o servidor.");
    $("host-ip").textContent = result.ip;
    $("host-status").textContent = "Servidor iniciando. Aguarde o PIN aparecer abaixo.";
    notify("Servidor do A51 iniciado.");
    setTimeout(refreshDeviceInfo, 900);
  } catch (_) { notify("Erro ao iniciar o servidor."); }
});
$("accessibility").addEventListener("click", () => {
  if (!nativeAvailable()) return notify("Disponível no APK instalado.");
  PlayOS.openAccessibilitySettings();
});
$("pair-btn").addEventListener("click", () => {
  if (!nativeAvailable()) return notify("Disponível no APK instalado.");
  const ip = $("remote-ip").value.trim();
  const pin = $("remote-pin").value.trim();
  if (!ip || pin.length !== 6) return notify("Digite o IP e o PIN de 6 dígitos.");
  try {
    const result = JSON.parse(PlayOS.pair(ip, pin));
    $("remote-status").textContent = result.message || "Pareamento concluído.";
    notify(result.message || "Pareamento concluído.");
  } catch (_) { notify("Falha ao parear com o A51."); }
});

function sendRemote(action, x = 0.5, y = 0.5, x2 = x, y2 = y) {
  if (!nativeAvailable()) return notify("Controle remoto disponível no APK.");
  try {
    const result = JSON.parse(PlayOS.remoteAction(action, x, y, x2, y2));
    if (!result.ok) $("remote-status").textContent = result.error || "Comando não executado.";
    else $("remote-status").textContent = "Comando enviado: " + action;
  } catch (_) { $("remote-status").textContent = "Falha ao enviar comando."; }
}
document.querySelectorAll("[data-action]").forEach((button) => {
  button.addEventListener("click", () => sendRemote(button.dataset.action));
});

const pad = $("touchpad");
let startPoint = null;
pad.addEventListener("pointerdown", (event) => {
  const rect = pad.getBoundingClientRect();
  startPoint = { x: (event.clientX - rect.left) / rect.width, y: (event.clientY - rect.top) / rect.height };
  pad.setPointerCapture(event.pointerId);
});
pad.addEventListener("pointerup", (event) => {
  if (!startPoint) return;
  const rect = pad.getBoundingClientRect();
  const end = { x: (event.clientX - rect.left) / rect.width, y: (event.clientY - rect.top) / rect.height };
  const distance = Math.hypot(end.x - startPoint.x, end.y - startPoint.y);
  if (distance < 0.035) sendRemote("TAP", startPoint.x, startPoint.y);
  else sendRemote("SWIPE", startPoint.x, startPoint.y, end.x, end.y);
  startPoint = null;
});
pad.addEventListener("pointercancel", () => { startPoint = null; });

function captureStarted() {
  $("mirror-status").textContent = "Captura autorizada no A51. Aguardando o Redmi solicitar a imagem.";
  refreshDeviceInfo();
}
function captureDenied() {
  $("mirror-status").textContent = "O Android não autorizou a captura de tela.";
}
$("capture-start").addEventListener("click", () => {
  if (!nativeAvailable()) return notify("Disponível no APK instalado.");
  PlayOS.requestScreenCapture();
  $("mirror-status").textContent = "Confirme o compartilhamento de tela na janela do Android.";
});
$("capture-stop").addEventListener("click", () => {
  if (!nativeAvailable()) return;
  PlayOS.stopScreenCapture();
  $("mirror-status").textContent = "Captura interrompida.";
  $("remote-screen").hidden = true;
  $("screen-placeholder").hidden = false;
});
function pollRemoteScreen() {
  if (!nativeAvailable()) return;
  try {
    const frame = PlayOS.fetchRemoteFrameBase64();
    if (frame) {
      $("remote-screen").src = "data:image/jpeg;base64," + frame;
      $("remote-screen").hidden = false;
      $("screen-placeholder").hidden = true;
      $("mirror-status").textContent = "Tela do A51 recebida pela rede local.";
    } else {
      $("mirror-status").textContent = "Conectado, mas ainda sem imagem. Inicie o compartilhamento no A51.";
    }
  } catch (_) {
    $("mirror-status").textContent = "Não foi possível receber a tela. Confira o pareamento e a rede.";
  }
}
$("mirror-connect").addEventListener("click", () => {
  if (!nativeAvailable()) return notify("Disponível no APK instalado.");
  if (mirrorTimer) {
    clearInterval(mirrorTimer);
    mirrorTimer = null;
    $("mirror-connect").textContent = "Ver tela no Redmi";
    $("mirror-status").textContent = "Visualização pausada.";
    return;
  }
  pollRemoteScreen();
  mirrorTimer = setInterval(pollRemoteScreen, 850);
  $("mirror-connect").textContent = "Parar visualização";
});
document.querySelectorAll(".mode").forEach((button) => {
  button.addEventListener("click", () => {
    const pc = button.dataset.mode === "pc";
    document.querySelectorAll(".mode").forEach((item) => item.classList.toggle("active", item.dataset.mode === button.dataset.mode));
    $("advanced").open = true;
    document.body.classList.toggle("mode-pc", pc);
    document.body.classList.toggle("mode-console", !pc);
    $("section-title").textContent = pc ? "Área de trabalho Linux" : "Sua biblioteca";
    if (pc) document.querySelector(".linux-panel").scrollIntoView({ behavior: "smooth", block: "center" });
    else document.querySelector(".app-list").scrollIntoView({ behavior: "smooth", block: "center" });
  });
});
document.body.classList.add("mode-console");
refreshDeviceInfo();
loadApps();

let linuxStatusTimer = null;
let linuxOutputTimer = null;
let previousLinuxOutput = "";
function updateLinuxStatus() {
  if (!nativeAvailable()) return;
  try {
    const s = JSON.parse(PlayOS.linuxStatus());
    $("linux-state").textContent = ({
      not_installed: "Debian não instalado", preparing: "Preparando instalação",
      discovering: "Localizando imagem Debian", downloading_checksum: "Verificando metadados",
      downloading: "Baixando Debian", verifying: "Validando integridade",
      extracting: "Extraindo sistema", installed: "Debian instalado",
      error: "Falha na instalação"
    })[s.state] || s.state;
    $("linux-detail").textContent = s.detail || "";
    $("linux-dot").className = "linux-dot" + (s.installed ? " ready" : (["preparing","discovering","downloading_checksum","downloading","verifying","extracting"].includes(s.state) ? " busy" : ""));
    const percent = s.total > 0 ? Math.min(100, Math.round(s.downloaded * 100 / s.total)) : (s.state === "extracting" ? 100 : 0);
    $("linux-progress-bar").style.width = percent + "%";
    $("linux-install").disabled = !!s.installed || ["preparing","discovering","downloading_checksum","downloading","verifying","extracting"].includes(s.state);
    $("linux-start").disabled = !s.installed || !!s.running;
    $("linux-stop").disabled = !s.running;
    $("linux-command").disabled = !s.running;
    $("linux-send").disabled = !s.running;
    if (s.installed && !s.running) $("linux-start").disabled = false;
  } catch (_) {}
}
function refreshLinuxOutput() {
  if (!nativeAvailable()) return;
  try {
    const value = PlayOS.linuxOutput();
    if (value !== previousLinuxOutput) {
      previousLinuxOutput = value;
      $("linux-output").textContent = value || "Terminal iniciado. Digite um comando.";
      $("linux-output").scrollTop = $("linux-output").scrollHeight;
    }
  } catch (_) {}
}
$("linux-install").addEventListener("click", () => {
  if (!nativeAvailable()) return notify("Disponível no APK instalado.");
  try {
    const s = JSON.parse(PlayOS.installLinux());
    $("linux-detail").textContent = s.detail || "Preparando…";
    notify("Instalação do Debian iniciada. Não feche o PlayOS.");
    updateLinuxStatus();
  } catch (_) { notify("Não foi possível iniciar a instalação."); }
});
$("linux-start").addEventListener("click", () => {
  if (!nativeAvailable()) return;
  try {
    const result = JSON.parse(PlayOS.startLinuxShell());
    if (!result.ok) return notify(result.error || "Falha ao abrir o terminal.");
    previousLinuxOutput = "";
    $("linux-output").textContent = "Abrindo shell Debian…";
    notify("Terminal Debian iniciado.");
    updateLinuxStatus();
  } catch (_) { notify("Erro ao iniciar o terminal."); }
});
function sendLinuxCommand() {
  const field = $("linux-command");
  const command = field.value.trim();
  if (!command || !nativeAvailable()) return;
  try {
    const result = JSON.parse(PlayOS.sendLinuxCommand(command));
    if (!result.ok) notify(result.error || "Comando não enviado.");
    else field.value = "";
  } catch (_) { notify("Falha ao enviar comando."); }
}
$("linux-send").addEventListener("click", sendLinuxCommand);
$("linux-command").addEventListener("keydown", (event) => {
  if (event.key === "Enter") sendLinuxCommand();
});
$("linux-stop").addEventListener("click", () => {
  if (!nativeAvailable()) return;
  PlayOS.stopLinuxShell();
  updateLinuxStatus();
  notify("Terminal fechado.");
});
let desktopStatusTimer = null;
function updateDesktopStatus() {
  if (!nativeAvailable()) return;
  try {
    const s = JSON.parse(PlayOS.desktopStatus());
    $("desktop-detail").textContent = s.detail || (s.installed ? "Desktop pronto" : "Aguardando instalação do Debian");
    $("desktop-dot").className = "linux-dot" + (s.running ? " ready" : (s.installing ? " busy" : ""));
    $("desktop-install").disabled = !JSON.parse(PlayOS.linuxStatus()).installed || s.installed || s.installing;
    $("desktop-start").disabled = !s.installed || s.running;
    $("desktop-open").disabled = !s.running;
    $("desktop-stop").disabled = !s.running;
    $("linux-auto-setup").disabled = s.installing || s.running;
    if (s.running) $("linux-auto-setup").textContent = "Linux pronto · conectar pelo Redmi";
    else if (s.installing) $("linux-auto-setup").textContent = "Configurando Linux automaticamente…";
    else $("linux-auto-setup").textContent = "Preparar Linux automaticamente";
    if (s.password && !$("desktop-password").textContent) {
      $("desktop-password").hidden = false;
      $("desktop-password").textContent = "Senha VNC: " + s.password;
    }
  } catch (_) {}
}
$("linux-auto-setup").addEventListener("click", () => {
  if (!nativeAvailable()) return notify("Disponível no APK instalado no A51.");
  try {
    const result = JSON.parse(PlayOS.setupLinuxDesktop());
    $("desktop-detail").textContent = result.detail || result.message || "Preparando Debian, desktop e conexão automaticamente…";
    $("linux-auto-setup").disabled = true;
    notify("O PlayOS vai baixar e configurar o Linux sozinho. Deixe o A51 ligado e conectado ao Wi-Fi.");
    updateDesktopStatus();
  } catch (_) {
    notify("Não foi possível iniciar a preparação automática do Linux.");
  }
});
$("desktop-install").addEventListener("click", () => {
  if (!nativeAvailable()) return;
  try {
    const result = JSON.parse(PlayOS.installDesktop());
    $("desktop-detail").textContent = result.detail || "Instalação do XFCE iniciada";
    notify("Instalação do desktop iniciada. Pode demorar e baixar vários pacotes.");
    updateDesktopStatus();
  } catch (_) { notify("Não foi possível iniciar a instalação do XFCE."); }
});
$("desktop-start").addEventListener("click", () => {
  if (!nativeAvailable()) return;
  try {
    const result = JSON.parse(PlayOS.startDesktop());
    if (!result.ok) return notify(result.error || "Falha ao iniciar desktop.");
    $("desktop-password").hidden = false;
    $("desktop-password").textContent = "Senha VNC: " + result.password + " · Guarde esta senha.";
    notify("Desktop iniciado. Abra no navegador do Redmi.");
    updateDesktopStatus();
  } catch (_) { notify("Erro ao iniciar XFCE/VNC."); }
});
$("desktop-open").addEventListener("click", () => {
  if (!nativeAvailable()) return;
  if (!PlayOS.openDesktop()) notify("Não foi possível abrir o endereço. Confira o Wi-Fi e o pareamento.");
});
$("desktop-stop").addEventListener("click", () => {
  if (!nativeAvailable()) return;
  PlayOS.stopDesktop();
  $("desktop-password").hidden = true;
  $("desktop-password").textContent = "";
  notify("Desktop encerrado.");
  updateDesktopStatus();
});
if (nativeAvailable()) {
  updateLinuxStatus();
  linuxStatusTimer = setInterval(updateLinuxStatus, 1000);
  linuxOutputTimer = setInterval(refreshLinuxOutput, 500);
  updateDesktopStatus();
  desktopStatusTimer = setInterval(updateDesktopStatus, 2000);
}

/* Quick connect controls for the simplified home */
$("quick-connect").addEventListener("click", () => {
  const ip = $("quick-ip").value.trim();
  const pin = $("quick-pin").value.trim();
  if (!ip || pin.length !== 6) return notify("Informe o endereço e o PIN de 6 dígitos.");
  if (!nativeAvailable()) return notify("Instale e abra o APK do PlayOS para conectar.");
  try {
    const result = JSON.parse(PlayOS.pair(ip, pin));
    $("quick-status").textContent = result.message || "Solicitação de conexão enviada.";
    $("remote-ip").value = ip;
    $("remote-pin").value = pin;
    $("remote-status").textContent = result.message || "Solicitação de conexão enviada.";
    notify(result.message || "Conexão solicitada.");
  } catch (_) { notify("Não foi possível conectar. Confira o endereço e o PIN."); }
});
$("quick-host").addEventListener("click", () => {
  $("advanced").open = true;
  $("start-host").click();
  $("quick-status").textContent = "O servidor local do A51 foi solicitado. Para acesso externo ainda é necessária uma VPN ou retransmissão segura.";
});
