<script lang="ts">
  import { goto } from "$app/navigation";
  import { ajax } from "$lib/utils";
  import type { PageData } from "./$types";

  export let data: PageData;
  let creating = false;
  let error = "";

  async function createJournal() {
    const name = data.journalName;
    creating = true;
    error = "";
    try {
      const { saved, message } = await ajax("/api/editor/save", {
        method: "POST",
        body: JSON.stringify({ name, content: "", operation: "create" }),
        background: true
      });
      if (saved) {
        await goto(`/ledger/editor/${encodeURIComponent(name)}`);
      } else {
        error = message || "Failed to create journal.";
      }
    } catch {
      error = "Failed to create journal.";
    } finally {
      creating = false;
    }
  }
</script>

<section class="section">
  <div class="container is-fluid">
    <h1 class="title is-4">No journal files found</h1>
    <p class="mb-4">Create the configured journal to start adding transactions.</p>
    <button class="button is-link" disabled={creating} on:click={createJournal}>
      Create {data.journalName}
    </button>
    {#if error}
      <p class="help is-danger" role="alert">{error}</p>
    {/if}
  </div>
</section>
