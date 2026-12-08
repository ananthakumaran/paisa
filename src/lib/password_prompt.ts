import { writable } from "svelte/store";

export interface PasswordRequest {
  message: string;
  incorrect: boolean;
  resolve: (password: string | null) => void;
}

/**
 * The password prompt currently waiting for an answer, shown by
 * PasswordModal.svelte. The desktop app can't use window.prompt():
 * WKWebView on macOS answers every prompt() with null, as if the user
 * had pressed cancel.
 */
export const passwordRequest = writable<PasswordRequest | null>(null);

/**
 * Asks the user for a password. Resolves with null if they cancel.
 *
 * @param message what the password is for
 * @param incorrect whether the previous attempt was rejected
 */
export function askPassword(message: string, incorrect = false): Promise<string | null> {
  return new Promise((resolve) => {
    passwordRequest.set({
      message,
      incorrect,
      resolve: (password) => {
        passwordRequest.set(null);
        resolve(password);
      }
    });
  });
}
