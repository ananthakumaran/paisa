import { redirect } from "@sveltejs/kit";
import { ajax } from "$lib/utils";
import type { PageLoad } from "./$types";

export const load: PageLoad = async ({ parent }) => {
  const { files } = await ajax("/api/editor/files");
  if (files.length > 0) {
    redirect(307, `/ledger/editor/${encodeURIComponent(files[0].name)}`);
  }

  await parent();
  return { journalName: USER_CONFIG.journal_path.split(/[/\\]/).pop() };
};
