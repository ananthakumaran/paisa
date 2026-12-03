<script lang="ts">
  import { onMount } from "svelte";
  import { sync } from "$lib/sync";
  import { isLoggedIn, isMobile, logout } from "$lib/utils";
  import { refresh } from "../../store";
  import { obscure } from "../../persisted_store";
  import { goto } from "$app/navigation";
  import ThemeSwitcher from "./ThemeSwitcher.svelte";
  import * as toast from "bulma-toast";

  async function syncWithLoader(request: Record<string, any>) {
    try {
      await sync(request);
    } finally {
      refresh();
    }
  }

  const obscureId = "obscure";
  let last = $obscure;
  obscure.subscribe(() => {
    if ($obscure === last) return;

    refresh();
  });

  function doLogout() {
    logout();
    goto("/login");
  }

  let showLogout = isLoggedIn();
  let isFullscreen = false;
  let desktopApp: DesktopApp = null;
  let dataDirectory = "";
  let isChangingDataDirectory = false;

  onMount(() => {
    let disposed = false;
    const updateFullscreen = () => {
      isFullscreen = Boolean(document.fullscreenElement);
    };
    document.addEventListener("fullscreenchange", updateFullscreen);

    if (typeof go !== "undefined" && go?.main?.App?.ChooseDataDirectory) {
      desktopApp = go.main.App;
      desktopApp
        .GetDataDirectory()
        .then((directory) => {
          if (!disposed) dataDirectory = directory;
        })
        .catch((error) => {
          if (disposed) return;
          const message = error instanceof Error ? error.message : String(error);
          toast.toast({
            message: `Could not read the data directory: ${message}`,
            type: "is-danger",
            duration: 7000
          });
        });
    }

    if (typeof runtime !== "undefined" && runtime.WindowIsFullscreen) {
      runtime.WindowIsFullscreen().then((fullscreen) => (isFullscreen = fullscreen));
    }

    return () => {
      disposed = true;
      document.removeEventListener("fullscreenchange", updateFullscreen);
    };
  });

  async function chooseDataDirectory() {
    if (!desktopApp || isChangingDataDirectory) return;
    isChangingDataDirectory = true;
    try {
      const directory = await desktopApp.ChooseDataDirectory();
      if (!directory) return;
      dataDirectory = directory;
      toast.toast({ message: "Data directory changed. Reloading Paisa…", type: "is-success" });
      window.setTimeout(() => window.location.reload(), 700);
    } catch (error) {
      const message = error instanceof Error ? error.message : String(error);
      toast.toast({
        message: `Could not change the data directory: ${message}`,
        type: "is-danger",
        duration: 7000
      });
    } finally {
      isChangingDataDirectory = false;
    }
  }

  async function toggleFullscreen() {
    if (typeof runtime !== "undefined" && runtime.WindowFullscreen && runtime.WindowUnfullscreen) {
      const currentFullscreen = runtime.WindowIsFullscreen
        ? await runtime.WindowIsFullscreen()
        : isFullscreen;
      if (currentFullscreen) {
        runtime.WindowUnfullscreen();
        isFullscreen = false;
      } else {
        runtime.WindowFullscreen();
        isFullscreen = true;
      }
      return;
    }

    if (document.fullscreenElement) {
      await document.exitFullscreen();
    } else {
      await document.documentElement.requestFullscreen();
    }
  }
</script>

<div class="dropdown ml-2 is-hoverable {isMobile() ? 'is-left' : 'is-right'}">
  <div class="dropdown-trigger dropdown-icon">
    <button class="button is-large" aria-haspopup="true">
      <span class="icon">
        <i class="fas fa-ellipsis-vertical" />
      </span>
    </button>
  </div>
  <div class="dropdown-menu" id="dropdown-menu4" role="menu">
    <div class="dropdown-content">
      {#if desktopApp}
        <div class="dropdown-item">
          <span class="is-size-7 has-text-weight-semibold">Data directory</span>
          <p class="is-size-7 has-text-grey" style="max-width: 26em; overflow-wrap: anywhere;">
            {dataDirectory || "Loading…"}
          </p>
        </div>
        <a
          on:click={chooseDataDirectory}
          aria-disabled={isChangingDataDirectory}
          class="dropdown-item icon-text"
        >
          <span class="icon is-small">
            <i class="fas fa-folder-open" />
          </span>
          <span>Choose data directory</span>
        </a>
        <hr class="dropdown-divider" />
      {/if}
      <a on:click={(_e) => syncWithLoader({ prices: true })} class="dropdown-item icon-text">
        <span class="icon is-small">
          <i class="fas fa-dollar-sign" />
        </span>
        <span>Update Prices</span></a
      >
      <a on:click={(_e) => syncWithLoader({ portfolios: true })} class="dropdown-item icon-text">
        <span class="icon is-small">
          <i class="fas fa-layer-group" />
        </span>
        <span>Update Mutual Fund Portfolios</span></a
      >
      <hr class="dropdown-divider" />
      <ThemeSwitcher menuItem />
      <hr class="dropdown-divider" />
      <a on:click={toggleFullscreen} class="dropdown-item icon-text">
        <span class="icon is-small">
          <i class="fas {isFullscreen ? 'fa-compress' : 'fa-expand'}" />
        </span>
        <span>{isFullscreen ? "Exit fullscreen" : "Fullscreen"}</span>
      </a>
      <hr class="dropdown-divider" />
      <a class="dropdown-item icon-text">
        <label for={obscureId} class="cursor-pointer w-full inline-block">
          <input bind:checked={$obscure} id={obscureId} type="checkbox" class="is-hidden" />
          <span class="ml-0 icon is-small">
            <i class="fas {$obscure ? 'fa-eye-slash' : 'fa-eye'}" />
          </span>
          <span>{$obscure ? "Show" : "Hide"} numbers</span>
        </label>
      </a>
      {#if showLogout}
        <hr class="dropdown-divider" />
        <a on:click={(_e) => doLogout()} class="dropdown-item icon-text">
          <span class="icon is-small">
            <i class="fas fa-arrow-right-from-bracket" />
          </span>
          <span>Logout</span>
        </a>
      {/if}
    </div>
  </div>
</div>
