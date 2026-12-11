import { ajax } from "$lib/utils";
import { ledger } from "$lib/parser";
import { StreamLanguage } from "@codemirror/language";
import { keymap, type KeyBinding } from "@codemirror/view";
import { EditorState as State } from "@codemirror/state";
import { EditorView } from "codemirror";
import { basicSetup } from "./editor/base";
import { history, undoDepth, redoDepth } from "@codemirror/commands";
import { linter, lintGutter, type Diagnostic } from "@codemirror/lint";
import _ from "lodash";
import { editorState, initialEditorState } from "../store";
import {
  CompletionContext,
  autocompletion,
  completeFromList,
  ifIn
} from "@codemirror/autocomplete";
import { MergeView } from "@codemirror/merge";
import { schedulePlugin } from "./transaction_tag";
import dayjs from "dayjs";

export { editorState } from "../store";

type PayeeNotes = Record<string, string[]>;

function transactionCompletion(
  context: CompletionContext,
  payees: string[],
  payeeNotes: PayeeNotes,
  notes: string[]
) {
  const line = context.state.doc.lineAt(context.pos);
  const cursor = context.pos - line.from;
  const beforeCursor = line.text.slice(0, cursor);
  const date = beforeCursor.match(/^\s*\d{4}[/-]\d{2}[/-]\d{2}\s+/);
  const generated = beforeCursor.match(/^\s*[~=]\s*/);
  const headerStart = date?.[0].length || generated?.[0].length;
  if (headerStart === undefined) return null;

  const pipe = beforeCursor.indexOf("|");
  if (pipe >= 0) {
    const payee = line.text
      .slice(headerStart, pipe)
      .replace(/^[*!]\s*/, "")
      .trim();
    let from = line.from + pipe + 1;
    if (line.text[from - line.from] === " ") from++;
    const typed = line.text.slice(from - line.from, cursor).trimStart();
    const payeeHistory = payeeNotes[payee] || [];
    const matchingPayeeNotes = payeeHistory.filter((note) =>
      note.toLocaleLowerCase().includes(typed.toLocaleLowerCase())
    );
    const matchingPayeeDetails = payees.flatMap((details) => {
      const separator = details.indexOf("|");
      if (
        separator < 0 ||
        details.slice(0, separator).trim().toLocaleLowerCase() !== payee.toLocaleLowerCase()
      ) {
        return [];
      }

      const memo = details.slice(separator + 1).trimStart();
      return memo.toLocaleLowerCase().includes(typed.toLocaleLowerCase()) ? [memo] : [];
    });
    const matchingHistory = (matchingPayeeNotes.length > 0 ? matchingPayeeNotes : notes).filter(
      (note) => note.toLocaleLowerCase().includes(typed.toLocaleLowerCase())
    );
    const options = _.uniq([...matchingPayeeDetails, ...matchingHistory]).map((note) => ({
      label: note
    }));
    return { from, options, validFor: /^[^|]*$/ };
  }

  const status = line.text.slice(headerStart).match(/^[*!]\s*/);
  const from = line.from + headerStart + (status?.[0].length || 0);
  const typed = line.text.slice(from - line.from, cursor);
  const typedLower = typed.toLocaleLowerCase();
  const matchingPayees = payees.filter((payee) => payee.toLocaleLowerCase().includes(typedLower));
  const payeeOptions = matchingPayees.flatMap((payee) => {
    const recentNote = payeeNotes[payee]?.[0];
    const payeeOption = { label: payee };
    if (!recentNote) return [payeeOption];
    return [
      payeeOption,
      {
        label: `${payee} | ${recentNote}`,
        apply: `${payee} | ${recentNote}`
      }
    ];
  });
  const matchingTransactions =
    typed.length > 0
      ? Object.entries(payeeNotes)
          .flatMap(([payee, payeeHistory]) => payeeHistory.map((note) => ({ payee, note })))
          .filter(({ payee, note }) =>
            `${payee} | ${note}`.toLocaleLowerCase().includes(typedLower)
          )
      : [];
  const transactionOptions = matchingTransactions.map(({ payee, note }) => ({
    label: `${payee} | ${note}`,
    apply: `${payee} | ${note}`
  }));
  const options = _.uniqBy([...payeeOptions, ...transactionOptions], "label");
  return options.length > 0 ? { from, options, validFor: /^[^|]*$/ } : null;
}

async function lint(editor: EditorView, name = ""): Promise<Diagnostic[]> {
  const doc = editor.state.doc;
  const response = await ajax("/api/editor/validate", {
    method: "POST",
    body: JSON.stringify({ name, content: editor.state.doc.toString() }),
    background: true
  });

  editorState.update((current) =>
    _.assign({}, current, { errors: response.errors, output: response.output })
  );

  return _.map(response.errors, (error) => {
    const lineFrom = doc.line(error.line_from);
    const lineTo = doc.line(error.line_to);
    return {
      message: error.message,
      severity: "error",
      from: lineFrom.from,
      to: lineTo.to
    };
  });
}

export function createDiffEditor(oldContent: string, newContent: string, dom: Element, name = "") {
  const extensions = [
    basicSetup,
    State.readOnly.of(true),
    StreamLanguage.define(ledger),
    EditorView.contentAttributes.of({ "data-enable-grammarly": "false" }),
    lintGutter(),
    linter((editor) => lint(editor, name))
  ];
  return new MergeView({
    a: { extensions: extensions, doc: oldContent },
    b: { extensions: extensions, doc: newContent },
    parent: dom,
    collapseUnchanged: {}
  });
}

export function createEditor(
  content: string,
  dom: Element,
  opts: {
    name?: string;
    autocompletions?: Record<string, string[]>;
    payeeNotes?: PayeeNotes;
    notes?: string[];
    readonly?: boolean;
    keybindings?: readonly KeyBinding[];
  }
) {
  editorState.set(initialEditorState);

  return new EditorView({
    extensions: [
      keymap.of(opts.keybindings || []),
      basicSetup,
      State.readOnly.of(!!opts.readonly),
      EditorView.contentAttributes.of({ "data-enable-grammarly": "false" }),
      StreamLanguage.define(ledger),
      lintGutter(),
      linter((editor) => lint(editor, opts.name)),
      history(),
      autocompletion({
        override: [
          (context: CompletionContext) => {
            if (context.matchBefore(/^20$/)) {
              return completeFromList([dayjs().format("YYYY/MM/DD") + " "])(context);
            }
            return null;
          },
          (context: CompletionContext) =>
            transactionCompletion(
              context,
              opts.autocompletions?.strong || [],
              opts.payeeNotes || {},
              opts.notes || []
            ),
          ..._.map(_.omit(opts.autocompletions || {}, "strong"), (options: string[], node) =>
            ifIn([node], completeFromList(options))
          )
        ]
      }),
      EditorView.updateListener.of((viewUpdate) => {
        editorState.update((current) =>
          _.assign({}, current, {
            hasUnsavedChanges: current.hasUnsavedChanges || viewUpdate.docChanged,
            undoDepth: undoDepth(viewUpdate.state),
            redoDepth: redoDepth(viewUpdate.state)
          })
        );
      }),
      schedulePlugin
    ],
    doc: content,
    parent: dom
  });
}

export function moveToEnd(editor: EditorView) {
  editor.dispatch(
    editor.state.update({
      effects: EditorView.scrollIntoView(editor.state.doc.length, { y: "end" })
    })
  );
}

export function moveToLine(editor: EditorView, lineNumber: number, cursor = false) {
  try {
    const line = editor.state.doc.line(lineNumber);
    editor.dispatch(
      editor.state.update({
        effects: EditorView.scrollIntoView(line.from, { y: "center" })
      })
    );

    if (cursor) {
      editor.dispatch({ selection: { anchor: line.from, head: line.from } });
    }
  } catch (_e) {
    // ignore invalid line number
  }
}

export function updateContent(editor: EditorView, content: string) {
  const head = editor.state.selection.main.head;
  const line = editor.state.doc.lineAt(head);
  const lineNumber = line.number;
  const column = head - line.from;
  editor.dispatch(
    editor.state.update({ changes: { from: 0, to: editor.state.doc.length, insert: content } })
  );

  const newLine = editor.state.doc.line(lineNumber);
  const newColumn = Math.min(newLine.from + column, newLine.to);
  editor.dispatch({ selection: { anchor: newColumn, head: newColumn } });
}

export function focus(editor: EditorView, retry = 5) {
  if (!editor.hasFocus) {
    editor.focus();
    if (!editor.hasFocus && retry > 0) {
      setTimeout(
        () => {
          try {
            focus(editor, retry - 1);
          } catch (e) {
            // ignore
          }
        },
        (5 - retry) * 100 + 100
      );
    }
  }
}
