package com.ratatoskr.mobile.archive

/** The files of `docs/examples/read-routes` of ratatoskr-chatgpt, as they are. */
internal object ChatGptExamples {
    const val CONVERSATIONS = """
        {
          "items": [
            {
              "created_at": null,
              "project_id": "01991000-0000-7000-8000-000000000001",
              "source_id": "01991000-0000-7000-8000-000000000002",
              "title": "Synthetic project conversation",
              "updated_at": null
            },
            {
              "created_at": "2026-11-02T06:13:20Z",
              "project_id": null,
              "source_id": "01991000-0000-7000-8000-000000000003",
              "title": "Soil",
              "updated_at": "2026-11-01T09:00:00Z"
            },
            {
              "created_at": "2026-11-01T08:00:00.25Z",
              "project_id": null,
              "source_id": "01991000-0000-7000-8000-000000000004",
              "title": "Hello",
              "updated_at": "2026-11-01T08:00:00Z"
            }
          ],
          "next_cursor": null
        }
"""

    const val CONVERSATION = """
        {
          "created_at": "2026-11-02T06:13:20Z",
          "current_message_id": "01991000-0000-7000-8000-000000000005",
          "message_count": 6,
          "project_id": null,
          "source_id": "01991000-0000-7000-8000-000000000003",
          "title": "Soil",
          "updated_at": "2026-11-01T09:00:00Z"
        }
"""

    const val MESSAGES = """
        {
          "items": [
            {
              "created_at": "2026-11-01T08:00:00.5Z",
              "message_id": "01991000-0000-7000-8000-000000000006",
              "parent_message_id": null,
              "part_count": 2,
              "parts": [
                {
                  "format": "plain",
                  "index": 0,
                  "kind": "text",
                  "name": null,
                  "next_cursor": null,
                  "text": "Which soil suits <roses>?"
                },
                {
                  "format": "json",
                  "index": 1,
                  "kind": "attachment",
                  "name": "soil.txt",
                  "next_cursor": null,
                  "text": "{\"id\": \"file-Aa11Bb22Cc33Dd44Ee55\", \"name\": \"soil.txt\", \"size\": 4, \"mime_type\": \"text/plain\"}"
                }
              ],
              "role": "user"
            },
            {
              "created_at": "2026-11-01T08:00:00.5Z",
              "message_id": "01991000-0000-7000-8000-000000000007",
              "parent_message_id": "01991000-0000-7000-8000-000000000006",
              "part_count": 1,
              "parts": [
                {
                  "format": "json",
                  "index": 0,
                  "kind": "thinking",
                  "name": null,
                  "next_cursor": null,
                  "text": "{\"thoughts\": [{\"content\": \"Roses like loam.\", \"summary\": \"Soil\"}], \"content_type\": \"thoughts\"}"
                }
              ],
              "role": "assistant"
            },
            {
              "created_at": "2026-11-01T08:00:00.5Z",
              "message_id": "01991000-0000-7000-8000-000000000008",
              "parent_message_id": "01991000-0000-7000-8000-000000000007",
              "part_count": 1,
              "parts": [
                {
                  "format": "json",
                  "index": 0,
                  "kind": "tool_call",
                  "name": "python",
                  "next_cursor": null,
                  "text": "{\"text\": \"ph(6.5)\", \"language\": \"unknown\", \"content_type\": \"code\"}"
                }
              ],
              "role": "assistant"
            },
            {
              "created_at": "2026-11-01T08:00:00.5Z",
              "message_id": "01991000-0000-7000-8000-000000000009",
              "parent_message_id": "01991000-0000-7000-8000-000000000008",
              "part_count": 1,
              "parts": [
                {
                  "format": "json",
                  "index": 0,
                  "kind": "tool_result",
                  "name": "python",
                  "next_cursor": null,
                  "text": "{\"text\": \"ok\", \"content_type\": \"execution_output\"}"
                }
              ],
              "role": "tool"
            },
            {
              "created_at": "2026-11-01T08:00:00.5Z",
              "message_id": "01991000-0000-7000-8000-000000000010",
              "parent_message_id": "01991000-0000-7000-8000-000000000009",
              "part_count": 1,
              "parts": [
                {
                  "format": "plain",
                  "index": 0,
                  "kind": "text",
                  "name": null,
                  "next_cursor": null,
                  "text": "Loam."
                }
              ],
              "role": "assistant"
            },
            {
              "created_at": "2026-11-01T08:00:00.5Z",
              "message_id": "01991000-0000-7000-8000-000000000005",
              "parent_message_id": "01991000-0000-7000-8000-000000000009",
              "part_count": 1,
              "parts": [
                {
                  "format": "plain",
                  "index": 0,
                  "kind": "text",
                  "name": null,
                  "next_cursor": null,
                  "text": "Clay works too."
                }
              ],
              "role": "assistant"
            }
          ],
          "next_cursor": null
        }
"""

    const val MESSAGE_PART = """
        {
          "format": "plain",
          "index": 0,
          "kind": "text",
          "name": null,
          "next_cursor": null,
          "text": "Which soil suits <roses>?"
        }
"""

    const val PROJECTS = """
        {
          "items": [
            {
              "description": "Invented fixture only",
              "first_seen_at": "2026-12-24T12:00:00Z",
              "source_id": "01991000-0000-7000-8000-000000000001",
              "title": "Synthetic project"
            }
          ],
          "next_cursor": null
        }
"""

    const val PROJECT = """
        {
          "conversation_count": 1,
          "description": "Invented fixture only",
          "first_seen_at": "2026-12-24T12:00:00Z",
          "instructions": "Preserve evidence.\n\nStay inert.",
          "next_cursor": null,
          "source_id": "01991000-0000-7000-8000-000000000001",
          "title": "Synthetic project"
        }
"""

    const val IMPORTS = """
        {
          "items": [
            {
              "acquisition": "consumer_export",
              "archive_id": "01991000-0000-7000-8000-000000000011",
              "completeness": {
                "counts": {
                  "ambiguous_files": 0,
                  "assets": 0,
                  "attachments_too_large": 0,
                  "conversations": 2,
                  "facts_too_large": 0,
                  "gaps": 1,
                  "messages": 7,
                  "missing_files": 1,
                  "missing_parts": 0,
                  "missing_trees": 0,
                  "replaced_characters": 0,
                  "unknown_files": 0,
                  "unknown_records": 0,
                  "unlinked_messages": 0,
                  "unreadable_files": 0,
                  "unreadable_records": 0,
                  "unreadable_times": 0
                },
                "status": "structurally_partial",
                "warnings": [
                  "missing_file"
                ]
              },
              "finished_at": "2026-12-24T12:00:00Z",
              "import_id": "01991000-0000-7000-8000-000000000012",
              "received_at": "2026-12-24T12:00:00Z",
              "size_bytes": 3093,
              "state": "partial"
            },
            {
              "acquisition": "consumer_export",
              "archive_id": "01991000-0000-7000-8000-000000000013",
              "completeness": {
                "counts": {
                  "assets": 0,
                  "attachments_too_large": 0,
                  "conversations": 1,
                  "facts_too_large": 0,
                  "gaps": 1,
                  "messages": 1
                },
                "status": "structurally_partial",
                "warnings": [
                  "unrecognized_record"
                ]
              },
              "finished_at": "2026-12-24T12:00:00Z",
              "import_id": "01991000-0000-7000-8000-000000000014",
              "received_at": "2026-12-24T12:00:00Z",
              "size_bytes": 1355,
              "state": "partial"
            }
          ],
          "next_cursor": null
        }
"""
}
