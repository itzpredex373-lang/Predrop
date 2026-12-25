const fileInput = document.querySelector("#fileInput");
const fileList = document.querySelector("#fileList");
const selectionText = document.querySelector("#selectionText");
const toast = document.querySelector("#toast");
let toastTimer;

function showToast(message) {
  toast.textContent = message;
  toast.classList.add("show");
  clearTimeout(toastTimer);
  toastTimer = setTimeout(() => toast.classList.remove("show"), 2400);
}

function formatSize(bytes) {
  if (bytes < 1024) return bytes + " B";
  if (bytes < 1024 * 1024) return (bytes / 1024).toFixed(1) + " KB";
  if (bytes < 1024 * 1024 * 1024) return (bytes / 1024 / 1024).toFixed(1) + " MB";
  return (bytes / 1024 / 1024 / 1024).toFixed(2) + " GB";
}

document.querySelector("#chooseButton").addEventListener("click", () => fileInput.click());
fileInput.addEventListener("change", () => {
  const files = Array.from(fileInput.files || []);
  fileList.replaceChildren();
  selectionText.textContent = files.length ? files.length + " file(s) selected · UI preview only" : "Choose files to prepare a transfer.";
  for (const file of files) {
    const item = document.createElement("li");
    const name = document.createElement("span");
    const size = document.createElement("small");
    name.textContent = file.name;
    size.textContent = formatSize(file.size);
    item.append(name, size);
    fileList.append(item);
  }
});

document.querySelectorAll(".device").forEach((button) => {
  button.addEventListener("click", () => showToast("Selected " + button.dataset.device + " · device connection is not implemented yet."));
});

document.querySelector("#pairButton").addEventListener("click", () => {
  showToast("QR and manual IP pairing will be added with the transfer engine.");
});

document.querySelector("#refreshButton").addEventListener("click", () => {
  showToast("This preview uses sample devices. Live discovery is coming later.");
});

document.querySelector("#settingsButton").addEventListener("click", () => {
  showToast("Settings will stay minimal in the first release.");
});
