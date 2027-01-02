(function () {
  "use strict";

  var API_URL = "https://api.github.com/repos/androidoreo8/Dazz-It-/releases/latest";
  var ALLOWED_PREFIX = "https://github.com/androidoreo8/Dazz-It-/";
  var RELEASES_PAGE = "https://github.com/androidoreo8/Dazz-It-/releases";

  var tagEl = document.getElementById("release-tag");
  var dateEl = document.getElementById("release-date");
  var listEl = document.getElementById("asset-list");
  var statusEl = document.getElementById("release-status");

  if (!tagEl || !dateEl || !listEl || !statusEl) {
    return;
  }

  function isAllowedAssetUrl(rawUrl) {
    if (typeof rawUrl !== "string") {
      return false;
    }
    try {
      var parsed = new URL(rawUrl);
      if (parsed.protocol !== "https:") {
        return false;
      }
      if (parsed.hostname !== "github.com") {
        return false;
      }
      if (parsed.username || parsed.password || parsed.port) {
        return false;
      }
      return parsed.href.indexOf(ALLOWED_PREFIX) === 0;
    } catch (err) {
      return false;
    }
  }

  function formatSize(bytes) {
    if (typeof bytes !== "number" || !isFinite(bytes) || bytes <= 0) {
      return "";
    }
    var mb = bytes / (1024 * 1024);
    return mb.toFixed(1) + " MB";
  }

  function formatDate(isoString) {
    if (typeof isoString !== "string") {
      return "";
    }
    var d = new Date(isoString);
    if (isNaN(d.getTime())) {
      return "";
    }
    try {
      return "Published " + d.toLocaleDateString(undefined, {
        year: "numeric",
        month: "long",
        day: "numeric"
      });
    } catch (err) {
      return "";
    }
  }

  function describeAsset(name) {
    var lower = String(name || "").toLowerCase();
    if (lower.indexOf("youtube-addon") !== -1) {
      return { order: 3, label: "Optional YouTube add-on", detail: "Separate backup app for YouTube playback. It never receives your account." };
    }
    if (lower.indexOf("armv8") !== -1) {
      return { order: 1, label: "Most phones (64-bit)", detail: "Recommended for most modern Android 8+ phones and tablets." };
    }
    if (lower.indexOf("armv7") !== -1) {
      return { order: 2, label: "Older devices (32-bit)", detail: "For older 32-bit Android 8+ phones and small music players." };
    }
    return { order: 4, label: "Release file", detail: "Android APK from the latest GitHub release." };
  }

  function showFallback(message) {
    statusEl.textContent = message;
    var row = document.createElement("li");
    row.className = "asset-row";

    var info = document.createElement("div");
    info.className = "asset-info";
    var strong = document.createElement("strong");
    strong.textContent = "Open GitHub Releases";
    var span = document.createElement("span");
    span.textContent = "Download the 64-bit, 32-bit, or optional YouTube add-on APK directly from GitHub.";
    info.appendChild(strong);
    info.appendChild(span);

    var link = document.createElement("a");
    link.className = "btn-primary";
    link.setAttribute("href", RELEASES_PAGE);
    link.setAttribute("rel", "noopener noreferrer");
    link.textContent = "View releases";

    row.appendChild(info);
    row.appendChild(link);
    listEl.replaceChildren(row);
  }

  if (typeof window.fetch !== "function") {
    showFallback("Could not check automatically in this browser.");
    return;
  }

  statusEl.textContent = "Checking GitHub Releases for the latest files...";

  fetch(API_URL, { headers: { Accept: "application/vnd.github+json" } })
    .then(function (response) {
      if (!response.ok) {
        throw new Error("GitHub request returned status " + response.status);
      }
      return response.json();
    })
    .then(function (data) {
      if (!data || typeof data !== "object") {
        throw new Error("Unexpected release response");
      }

      var tag = typeof data.tag_name === "string" ? data.tag_name : "Latest release";
      tagEl.textContent = "Dazz It! " + tag;
      dateEl.textContent = formatDate(data.published_at);

      var rawAssets = Array.isArray(data.assets) ? data.assets : [];
      var items = [];

      for (var i = 0; i < rawAssets.length; i += 1) {
        var asset = rawAssets[i];
        if (!asset || typeof asset !== "object") {
          continue;
        }
        var name = typeof asset.name === "string" ? asset.name : "";
        var url = asset.browser_download_url;
        if (!name || name.toLowerCase().slice(-4) !== ".apk") {
          continue;
        }
        if (!isAllowedAssetUrl(url)) {
          continue;
        }
        var meta = describeAsset(name);
        items.push({
          order: meta.order,
          label: meta.label,
          detail: meta.detail,
          name: name,
          url: url,
          size: formatSize(asset.size)
        });
      }

      if (items.length === 0) {
        showFallback("No verified APK links were returned. Use the releases page instead.");
        return;
      }

      items.sort(function (a, b) {
        return a.order - b.order;
      });

      var fragment = document.createDocumentFragment();
      for (var j = 0; j < items.length; j += 1) {
        var item = items[j];
        var li = document.createElement("li");
        li.className = "asset-row";

        var info = document.createElement("div");
        info.className = "asset-info";

        var title = document.createElement("strong");
        title.textContent = item.label;

        var desc = document.createElement("span");
        desc.textContent = item.detail;

        var fileLine = document.createElement("span");
        fileLine.textContent = item.size ? item.name + " (" + item.size + ")" : item.name;

        info.appendChild(title);
        info.appendChild(desc);
        info.appendChild(fileLine);

        var btn = document.createElement("a");
        btn.className = item.order === 1 ? "btn-primary" : "btn-secondary";
        btn.setAttribute("href", item.url);
        btn.setAttribute("rel", "noopener noreferrer");
        btn.textContent = "Download APK";

        li.appendChild(info);
        li.appendChild(btn);
        fragment.appendChild(li);
      }

      listEl.replaceChildren(fragment);
      statusEl.textContent = "Direct links loaded from GitHub Releases for androidoreo8/Dazz-It-.";
    })
    .catch(function () {
      showFallback("Could not load live release links right now. Use the GitHub Releases page below.");
    });
})();
