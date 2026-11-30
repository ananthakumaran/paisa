<script lang="ts">
  import { sync } from "$lib/sync";
  import { refresh } from "../../store";

  async function syncJournal() {
    try {
      await sync({ journal: true });
    } finally {
      refresh();
    }
  }
</script>

<button
  type="button"
  class="button is-small sync-journal-button"
  on:click={syncJournal}
>
  <span class="icon is-small">
    <i class="fa-regular fa-file-lines" />
  </span>
  <span>Sync Journal</span>
</button>

<style>
  .sync-journal-button {
    white-space: nowrap;
  }
</style>
