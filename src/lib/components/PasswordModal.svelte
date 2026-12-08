<script lang="ts">
  import Modal from "$lib/components/Modal.svelte";
  import { passwordRequest } from "$lib/password_prompt";
  import { tick } from "svelte";

  let active = false;
  let password = "";
  let input: HTMLInputElement;

  $: if ($passwordRequest) {
    open();
  }

  // Modal closes itself when the background is clicked; treat that as cancel.
  $: if (!active && $passwordRequest) {
    $passwordRequest.resolve(null);
  }

  async function open() {
    password = "";
    active = true;
    await tick();
    input?.focus();
  }

  function submit() {
    active = false;
    $passwordRequest?.resolve(password);
  }

  function cancel() {
    active = false;
    $passwordRequest?.resolve(null);
  }
</script>

<Modal bind:active width="min(480px, 100vw)">
  <svelte:fragment slot="head">
    <p class="modal-card-title">Password required</p>
    <button class="delete" aria-label="close" on:click={cancel} />
  </svelte:fragment>
  <form slot="body" id="password-prompt" on:submit|preventDefault={submit}>
    <div class="field">
      <label class="label" for="password-prompt-input">{$passwordRequest?.message ?? ""}</label>
      <div class="control">
        <input
          id="password-prompt-input"
          class="input"
          class:is-danger={$passwordRequest?.incorrect}
          type="password"
          autocomplete="off"
          bind:this={input}
          bind:value={password}
        />
      </div>
      {#if $passwordRequest?.incorrect}
        <p class="help is-danger" role="alert">Incorrect password, try again.</p>
      {/if}
    </div>
  </form>
  <svelte:fragment slot="foot">
    <button class="button is-success" type="submit" form="password-prompt">Open</button>
    <button class="button" on:click={cancel}>Cancel</button>
  </svelte:fragment>
</Modal>
