# The `.survix.json` file format

Survix stores and exports surveys as readable, versioned JSON. A stored survey (in the
app's private storage, one file per survey) and an exported one are the same file, so any
tool that reads JSON can reuse a survey, and any file following this page can be imported.

## Envelope

```json
{
  "format": "survix",
  "version": 2,
  "surveys": [ { "...": "a survey" } ],
  "responses": [ { "...": "the responses to one of them" } ]
}
```

| Field | Type | Meaning |
|---|---|---|
| `format` | string | Always `"survix"`. |
| `version` | integer | Format version. Survix refuses files with a higher version than it knows, and says the app needs updating. |
| `surveys` | array | One or more surveys. "Export all" writes every survey into one file. |
| `responses` | array | Since version 2, optional. The responses collected for these surveys (see [Responses](#responses)). Written by "Export all" and by "Export with responses"; a survey exported on its own, or shared, carries none. |

Version 1 files (no `responses`) are still read as they are.

A bare survey object (with a `blocks` array and no envelope) is also accepted on import.
Unknown fields are ignored, so files can carry extra data.

## Survey

| Field | Type | Meaning |
|---|---|---|
| `id` | string | Letters, digits, `-` or `_`, at most 64 characters. Importing never overwrites: a survey whose id already exists gets a new one. |
| `title` | string | |
| `description` | string | Introduction shown before the first block. |
| `blocks` | array | The blocks, in order. |
| `createdAt`, `updatedAt` | integer | Milliseconds since 1970-01-01 UTC. |

## Blocks

Every block has an `id` and a `type`. Every block except `section` is a question and also has
`label` (the question), `help` (a note under it) and `required` (boolean).

| `type` | Extra fields |
|---|---|
| `section` | `title`, `text`. A heading; asks nothing and is not numbered. |
| `text` | `long` (boolean: paragraph instead of one line), `placeholder`. |
| `choice` | `options` (array of `{ "id", "label" }`), `multiple` (boolean: several answers), `allowOther` (boolean: an "Other" option with a free-text field). |
| `yes_no` | — |
| `rating` | `max` (2 to 10: the scale runs from 1 to `max`), `minLabel`, `maxLabel`. |
| `number` | `min`, `max` (optional numbers), `unit`. |
| `date` | — |

When reading a file, Survix repairs what it safely can: blank or duplicated ids get new ones,
a `rating.max` outside 2–10 is clamped, and number bounds given in the wrong order are swapped.

## Responses

Each entry of `responses` holds every response to one survey:

| Field | Type | Meaning |
|---|---|---|
| `surveyId` | string | The `id` of a survey in the same file. Entries for a survey that is not in the file are ignored. |
| `revisions` | array | The survey as respondents saw it, one copy each time its blocks changed between two responses. Answers point at the blocks of their revision, so editing a survey never changes what an old response means. |
| `responses` | array | One object per filled-in survey, oldest first. |

A response:

| Field | Type | Meaning |
|---|---|---|
| `id` | string | |
| `submittedAt` | integer | Milliseconds since 1970-01-01 UTC. |
| `revision` | integer | Index in `revisions` of the survey this response answers. |
| `answers` | object | Block id → answer. A question left unanswered has no entry. |

Every answer has a `type`, like blocks:

| `type` | Fields |
|---|---|
| `text` | `value` (string). |
| `number` | `value` (number). |
| `yes_no` | `value` (boolean). |
| `rating` | `value` (1 to the question's `max`). |
| `date` | `value` (integer: the day at 00:00 UTC, in milliseconds). |
| `choice` | `ids` (the ticked option ids, in the options' order), `other` (the text typed after "Other", absent when none). |

```json
{ "surveyId": "6c0d…", "revisions": [ { "...": "the survey" } ],
  "responses": [ { "id": "r1", "submittedAt": 1764504000000, "revision": 0,
    "answers": { "b2": { "type": "rating", "value": 4 },
                 "b3": { "type": "choice", "ids": ["o1"], "other": "Parking" } } } ] }
```

On the phone, responses are stored next to the surveys, one `<survey id>.responses.json` file
per survey (`{ "format": "survix-responses", "version": 1, "set": { … } }`, the entry above).
On import, responses follow their survey, even when it gets a new id.

## CSV export

"Export as a spreadsheet (.csv)" writes one row per response and one column per question, after
a first column with the time it was sent. Columns follow the survey as it is now; questions removed
since come after them, so no answer is dropped. The file is UTF-8 with a byte-order mark and CRLF
line ends, values are quoted when needed (RFC 4180), and free text starting with `=`, `+`, `-` or
`@` is prefixed with `'` so spreadsheets show it instead of running it.

## Example

```json
{
  "format": "survix",
  "version": 2,
  "surveys": [
    {
      "id": "6c0d2b8e-3f5a-4d3b-9f43-0f0d5e1c2a77",
      "title": "Your feedback after the visit",
      "description": "Five minutes to help us welcome you better.",
      "blocks": [
        { "type": "section", "id": "b1", "title": "Your visit", "text": "" },
        { "type": "rating", "id": "b2", "label": "How would you rate the welcome?", "help": "",
          "required": true, "max": 5, "minLabel": "Poor", "maxLabel": "Excellent" },
        { "type": "choice", "id": "b3", "label": "What could be improved?", "help": "",
          "required": false, "multiple": true, "allowOther": false,
          "options": [ { "id": "o1", "label": "Waiting time" }, { "id": "o2", "label": "Signs" } ] }
      ],
      "createdAt": 1763769600000,
      "updatedAt": 1763769600000
    }
  ]
}
```

## Markdown export

"Export as text (.md)" writes the survey as Markdown, in the interface language: numbered
questions, `- [ ]` boxes for options, blank lines to write on. It is meant for printing or for
pasting into a document, and cannot be imported back.
