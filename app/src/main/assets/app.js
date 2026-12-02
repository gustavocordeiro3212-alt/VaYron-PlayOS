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
    document.querySelectorAll(".mode").forEach((item) => item.classList.toggle("active", item === button));
    const pc = button.dataset.mode === "pc";
    $("section-title").textContent = pc ? "Modo PC · experimental" : "Sua biblioteca";
    if (pc) document.querySelector(".pc-panel").scrollIntoView({ behavior: "smooth", block: "center" });
  });
});
refreshDeviceInfo();
loadApps();
