<script lang="ts">
  import { sync } from "$lib/sync";
  import { refresh } from "../../store";

  export let compact = false;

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
  class="button {compact ? 'is-small' : 'is-large'} sync-journal-button"
  on:click={syncJournal}
>
  <span class="icon" class:is-small={compact}>
    <i class="fa-regular fa-file-lines" />
  </span>
  <span>Sync Journal</span>
</button>

<style>
  .sync-journal-button {
    white-space: nowrap;
  }
</style>
