// Apply theme and glass mode before first paint to prevent flashing.
(function () {
  try {
    const theme = localStorage.getItem("themeMode") || "system";
    const isDark =
      theme === "dark" ||
      (theme === "system" && window.matchMedia("(prefers-color-scheme: dark)").matches);

    if (isDark) {
      document.documentElement.classList.add("pf-v6-theme-dark");
    }

    if (localStorage.getItem("glassMode") === "true") {
      document.documentElement.classList.add("pf-v6-theme-glass");
    }
  } catch (e) {
    // Fail silently if localStorage is not available
  }
})();
