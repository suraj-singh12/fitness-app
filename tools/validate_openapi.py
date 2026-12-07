#!/usr/bin/env python3
"""Validates docs/api/openapi.yaml as OpenAPI 3 and checks docs/api/examples/*.json against its component schemas.

Install: pip install openapi-spec-validator jsonschema   (PYTHONPATH may point at a --target install)
"""
import json, pathlib, sys
import yaml
from openapi_spec_validator import validate
from jsonschema import Draft4Validator, RefResolver

ROOT = pathlib.Path(__file__).resolve().parents[1]
spec = yaml.safe_load((ROOT / "docs/api/openapi.yaml").read_text())
validate(spec)
print("openapi.yaml is a valid OpenAPI", spec["openapi"], "document")

# OpenAPI 3.0 schemas are close to JSON Schema draft 4 (nullable is handled by rewriting).
def fix(node):
    if isinstance(node, dict):
        if node.get("nullable") and "type" in node:
            node["type"] = [node["type"], "null"]
        for v in node.values(): fix(v)
    elif isinstance(node, list):
        for v in node: fix(v)
fix(spec["components"])
mapping = {"push-request-create.json": "PushRequest", "push-request-edit-and-delete.json": "PushRequest",
           "push-response.json": "PushResponse", "changes-response.json": "ChangesResponse"}
failed = False
for name, schema in mapping.items():
    doc = json.loads((ROOT / "docs/api/examples" / name).read_text())
    resolver = RefResolver.from_schema({"components": spec["components"]})
    errors = list(Draft4Validator({"$ref": "#/components/schemas/" + schema}, resolver=resolver).iter_errors(doc))
    for e in errors:
        failed = True; print("FAIL", name, "/".join(map(str, e.path)), e.message[:200])
    print("ok  " if not errors else "FAIL", name, "against", schema)
sys.exit(1 if failed else 0)
