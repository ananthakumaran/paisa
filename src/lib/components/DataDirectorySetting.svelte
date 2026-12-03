<script lang="ts">
  import { onMount } from "svelte";
  import * as toast from "bulma-toast";

  export let compact = false;

  let desktopApp: DesktopApp = null;
  let dataDirectory = "";
  let isLoading = true;
  let isChanging = false;
  let isDisposed = false;

  function connectToDesktopApp(): boolean {
    const app = window.go?.main?.App;
    if (!app?.GetDataDirectory || !app?.ChooseDataDirectory) return false;

    desktopApp = app;
    app
      .GetDataDirectory()
      .then((directory) => {
        if (!isDisposed) dataDirectory = directory;
      })
      .catch((error) => {
        if (isDisposed) return;
        const message = error instanceof Error ? error.message : String(error);
        toast.toast({
          message: `Could not read the data directory: ${message}`,
          type: "is-danger",
          duration: 7000
        });
      })
      .finally(() => {
        if (!isDisposed) isLoading = false;
      });

    return true;
  }

  onMount(() => {
    isDisposed = false;
    if (connectToDesktopApp()) {
      return () => {
        isDisposed = true;
      };
    }

    let attempts = 0;
    const timer = window.setInterval(() => {
      attempts += 1;
      if (connectToDesktopApp() || attempts >= 50) {
        window.clearInterval(timer);
        if (!desktopApp) isLoading = false;
      }
    }, 100);

    return () => {
      isDisposed = true;
      window.clearInterval(timer);
    };
  });

  async function chooseDataDirectory() {
    if (!desktopApp || isChanging) return;
    isChanging = true;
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
      isChanging = false;
    }
  }
</script>

{#if desktopApp}
  {#if compact}
    <div class="dropdown-item">
      <span class="is-size-7 has-text-weight-semibold">Data directory</span>
      <p class="is-size-7 has-text-grey" style="max-width: 26em; overflow-wrap: anywhere;">
        {isLoading ? "Loading…" : dataDirectory}
      </p>
    </div>
    <a on:click={chooseDataDirectory} aria-disabled={isChanging} class="dropdown-item icon-text">
      <span class="icon is-small">
        <i class="fas fa-folder-open" />
      </span>
      <span>Change data directory</span>
    </a>
    <hr class="dropdown-divider" />
  {:else}
    <div class="box px-3">
      <h3 class="is-size-5 mb-1">Data directory</h3>
      <p class="has-text-grey mb-3">
        Paisa stores its config, database, and journal in this folder.
      </p>
      <div
        class="is-flex is-align-items-center is-justify-content-space-between"
        style="gap: 1rem;"
      >
        <p class="is-size-7" style="overflow-wrap: anywhere;">
          {isLoading ? "Loading…" : dataDirectory}
        </p>
        <button
          on:click={chooseDataDirectory}
          class="button is-light is-small {isChanging && 'is-loading'}"
          disabled={isChanging}
        >
          Change folder
        </button>
      </div>
    </div>
  {/if}
{/if}
