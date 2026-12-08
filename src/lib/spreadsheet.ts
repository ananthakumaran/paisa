import Papa from "papaparse";
import * as XLSX from "xlsx";
import _ from "lodash";
import { format } from "./journal";
import { PasswordRequiredError, pdf2array } from "./pdf";
import { askPassword } from "./password_prompt";
import * as XlsxPopulate from "xlsx-populate";

interface Result {
  data: string[][];
  error?: string;
}

export function parse(file: File): Promise<Result> {
  let extension = file.name.split(".").pop();
  extension = extension?.toLowerCase();
  if (extension === "csv" || extension === "txt") {
    return parseCSV(file);
  } else if (extension === "xlsx" || extension === "xls") {
    return parseXLSX(file);
  } else if (extension === "pdf") {
    return parsePDF(file);
  }
  throw new Error(`Unsupported file type ${extension}`);
}

export const columnName = XLSX.utils.encode_col;

export function asRows(result: Result): Array<Record<string, any>> {
  return _.map(result.data, (row, i) => {
    return _.chain(row)
      .map((cell, j) => {
        return [columnName(j), cell];
      })
      .concat([["index", i as any]])
      .fromPairs()
      .value();
  });
}

export function render(
  rows: Array<Record<string, any>>,
  template: Handlebars.TemplateDelegate,
  options: { reverse?: boolean; trim?: boolean } = {}
) {
  const widestRow = _.maxBy(rows, _.size);
  const columns = _.range(Math.max(26, _.size(widestRow) - 1)).map(columnName);
  const columnRefs = _.zipObject(columns, columns);
  const output: string[] = [];
  _.each(rows, (row) => {
    let rendered = template(_.assign({ ROW: row, SHEET: rows }, columnRefs));
    if (options.trim) {
      rendered = _.trim(rendered);
    }
    if (!_.isEmpty(rendered)) {
      output.push(rendered);
    }
  });
  if (options.reverse) {
    output.reverse();
  }

  if (options.trim) {
    return format(output.join("\n\n"));
  } else {
    return format(output.join(""));
  }
}

function parseCSV(file: File): Promise<Result> {
  return new Promise((resolve, reject) => {
    Papa.parse<string[]>(file, {
      skipEmptyLines: true,
      complete: function (results) {
        resolve(results);
      },
      error: function (error) {
        reject(error);
      },
      delimitersToGuess: [",", "\t", "|", ";", Papa.RECORD_SEP, Papa.UNIT_SEP, "^"]
    });
  });
}

async function parseXLSX(file: File): Promise<Result> {
  const buffer = await readFile(file);
  try {
    const sheet = XLSX.read(buffer, { type: "binary" });
    const json = XLSX.utils.sheet_to_json<string[]>(sheet.Sheets[sheet.SheetNames[0]], {
      header: 1,
      blankrows: false,
      rawNumbers: false
    });
    return { data: json };
  } catch (e) {
    if (/password-protected/.test(e.message)) {
      return parsePasswordProtectedXLSX(buffer);
    }
    throw e;
  }
}

async function parsePasswordProtectedXLSX(buffer: ArrayBuffer): Promise<Result> {
  let incorrect = false;
  for (;;) {
    const password = await askPassword("This XLSX file is password protected.", incorrect);
    if (password === null) {
      return { data: [], error: "Password required." };
    }

    let workbook: any;
    try {
      // Node's ESM loader exposes this CommonJS module only as `default`.
      const populate = (XlsxPopulate as any).default ?? XlsxPopulate;
      workbook = await populate.fromDataAsync(buffer, { password });
    } catch (e) {
      incorrect = true;
      continue;
    }

    const sheet = workbook.sheet(0);
    if (!sheet) {
      return { data: [], error: "Unable to parse Password protected XLSX" };
    }

    let json = sheet.usedRange().value();
    json = _.map(json, (row) => {
      return _.map(row, (cell) => {
        if (cell) {
          return cell.toString();
        }
        return "";
      });
    });

    return { data: json };
  }
}

async function parsePDF(file: File): Promise<Result> {
  const buffer = await readFile(file);
  try {
    const array = await pdf2array(buffer);
    return { data: array };
  } catch (e) {
    if (e instanceof PasswordRequiredError) {
      return { data: [], error: e.message };
    }
    throw e;
  }
}

function readFile(file: File): Promise<ArrayBuffer> {
  return new Promise((resolve, reject) => {
    const reader = new FileReader();
    reader.onload = (event) => {
      resolve(event.target.result as ArrayBuffer);
    };
    reader.onerror = (event) => {
      reject(event);
    };
    reader.readAsArrayBuffer(file);
  });
}
