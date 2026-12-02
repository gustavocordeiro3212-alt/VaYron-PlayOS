const modes = document.querySelectorAll(".mode");
const title = document.getElementById("section-title");
const featureTitle = document.getElementById("feature-title");
const featureCopy = document.getElementById("feature-copy");
const toast = document.getElementById("toast");
let toastTimer;

function notify(message) {
  toast.textContent = message;
  toast.classList.add("show");
  clearTimeout(toastTimer);
  toastTimer = setTimeout(() => toast.classList.remove("show"), 2400);
}

modes.forEach((button) => {
  button.addEventListener("click", () => {
    const isPc = button.dataset.mode === "pc";
    modes.forEach((item) => {
      const active = item === button;
      item.classList.toggle("active", active);
      item.setAttribute("aria-selected", String(active));
    });
    title.textContent = isPc ? "Modo PC" : "Modo Console";
    featureTitle.textContent = isPc ? "Seu espaço desktop" : "Central de jogos";
    featureCopy.textContent = isPc
      ? "A base para um ambiente Linux experimental e ferramentas de produtividade."
      : "Um lugar para organizar e iniciar suas experiências Android.";
  });
});

document.getElementById("explore-btn").addEventListener("click", () => {
  notify("A biblioteca de jogos será adicionada em uma próxima versão.");
});

document.querySelectorAll(".quick-card").forEach((card) => {
  card.addEventListener("click", () => {
    const label = card.querySelector("strong").textContent;
    notify(label + " — recurso em desenvolvimento.");
  });
});
