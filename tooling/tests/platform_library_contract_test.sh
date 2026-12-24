#!/usr/bin/env bash

set -euo pipefail

repository_root="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
document="$repository_root/contracts/platform-openapi.json"

jq -e '
  .paths["/v1/library/search"].get.operationId == "searchLibrary" and
  .paths["/v1/library/items/{analysis_id}/read-state"].put.operationId == "replaceLibraryReadState" and
  .paths["/v1/library/items/{analysis_id}"].get != null and
  .paths["/v1/library/items/{analysis_id}/document"].get != null and
  .paths["/v1/library/items/{analysis_id}/favorite"].put != null and
  (.paths["/v1/library/items/{analysis_id}/tags/{tag_id}"] | .put != null and .delete != null) and
  (.paths["/v1/library/tags"] | .get != null and .post != null) and
  (.paths["/v1/library/tags/{tag_id}"] | .patch != null and .delete != null) and
  (.paths["/v1/library/collections"] | .get != null and .post != null) and
  (.paths["/v1/library/collections/{collection_id}"] | .get != null and .patch != null and .delete != null) and
  (.paths["/v1/library/collections/{collection_id}/items/{analysis_id}"] | .put != null and .delete != null) and
  .components.schemas.LibraryPage.required == ["items", "limit", "offset", "has_more"] and
  .components.schemas.LibraryItem.required == ["analysis_id", "document_id", "title", "read_state"] and
  .components.schemas.ReplaceReadState.additionalProperties == false and
  .components.schemas.ReplaceReadState.required == ["read_state"] and
  .components.schemas.ReadStateResource.additionalProperties == false and
  .components.schemas.ReadStateResource.required == ["read_state"]
' "$document" >/dev/null || {
  echo "not ok - pinned_document_exposes_every_library_route_that_the_app_calls: a route or an exact read-state resource is missing" >&2
  exit 1
}

echo "ok - pinned_document_exposes_every_library_route_that_the_app_calls"
