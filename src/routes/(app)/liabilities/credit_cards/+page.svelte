<script lang="ts">
  import CreditCardCard from "$lib/components/CreditCardCard.svelte";
  import ZeroState from "$lib/components/ZeroState.svelte";
  import { ajax, helpUrl, type CreditCardSummary } from "$lib/utils";
  import _ from "lodash";
  import { onMount } from "svelte";

  let isEmpty = false;
  let creditCards: CreditCardSummary[] = [];
  let showClosed = false;
  $: closedCount = _.filter(creditCards, "closed").length;
  $: visibleCards = showClosed ? creditCards : _.reject(creditCards, "closed");

  onMount(async () => {
    ({ creditCards } = await ajax("/api/credit_cards"));
    // closed cards last; stable sort keeps config order otherwise
    creditCards = _.sortBy(creditCards, (c) => c.closed);
    if (_.isEmpty(creditCards)) {
      isEmpty = true;
    }
  });
</script>

<section class="section">
  <div class="container is-fluid">
    <div class="columns flex-wrap">
      <div class="column is-12">
        {#if closedCount > 0}
          <label class="checkbox is-size-7 has-text-grey mb-3">
            <input type="checkbox" bind:checked={showClosed} />
            Show closed cards ({closedCount})
          </label>
        {/if}
        <div class="credit-card-container">
          {#each visibleCards as creditCard}
            <CreditCardCard {creditCard} />
          {/each}
        </div>
      </div>
    </div>
    <div class="columns flex-wrap">
      <div class="column is-12">
        <ZeroState item={!isEmpty}>
          <strong>Oops!</strong> You haven't configured any credit cards yet. Checkout the
          <a href={helpUrl("credit-card")}>docs</a> page to get started.
        </ZeroState>
      </div>
    </div>
  </div>
</section>
