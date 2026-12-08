import assert from "node:assert/strict";
import { afterEach, describe, test } from "node:test";
import fs from "fs";
import _ from "lodash";

import { parse } from "./spreadsheet";
import { passwordRequest } from "./password_prompt";

// Both fixtures are protected with this password.
const PASSWORD = "ABCDE1234F";

const ROWS = [
  ["Date", "Description", "Amount"],
  ["05-Mar-2026", "Purchase", "80000.00"],
  ["24-Mar-2026", "Redemption", "34484.18"]
];

let unsubscribe: () => void = _.noop;

// Plays the user's part: answers each password prompt in turn, and records
// whether the prompt said the previous password was incorrect.
function answerPrompts(answers: (string | null)[]) {
  const prompts: { incorrect: boolean }[] = [];
  unsubscribe = passwordRequest.subscribe((request) => {
    if (request) {
      prompts.push({ incorrect: request.incorrect });
      request.resolve(answers.shift() ?? null);
    }
  });
  return prompts;
}

function file(name: string) {
  return new File([fs.readFileSync(`fixture/password/${name}`)], name);
}

afterEach(() => unsubscribe());

for (const name of ["statement.pdf", "statement.xlsx"]) {
  describe(`password protected ${name}`, () => {
    test("opens with the right password", async () => {
      const prompts = answerPrompts([PASSWORD]);
      const result = await parse(file(name));
      assert.deepEqual(result.data, ROWS);
      assert.equal(result.error, undefined);
      assert.deepEqual(prompts, [{ incorrect: false }]);
    });

    test("asks again after a wrong password", async () => {
      const prompts = answerPrompts(["wrong", PASSWORD]);
      const result = await parse(file(name));
      assert.deepEqual(result.data, ROWS);
      assert.deepEqual(prompts, [{ incorrect: false }, { incorrect: true }]);
    });

    test("returns an error instead of throwing when cancelled", async () => {
      answerPrompts([null]);
      const result = await parse(file(name));
      assert.deepEqual(result, { data: [], error: "Password required." });
    });
  });
}
