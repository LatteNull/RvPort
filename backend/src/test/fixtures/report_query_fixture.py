"""确定性假数据；只输出供独立本地验收数据库导入的 SQL，不访问部署环境。"""
import json
import uuid


def identity(label):
    return str(uuid.uuid5(uuid.NAMESPACE_URL, "rvport-query-fixture/" + label))


def fixture(target_bytes, count=800):
    if target_bytes < 1 or count < 1:
        raise ValueError("positive fixture size required")
    tag = str(target_bytes)
    report, project, source, task = [identity(tag + "/" + x) for x in ("report", "project", "source", "task")]
    files = [{"fileKey": "f" + str(i), "path": f"src/group{i // 10}/file{i:03}.c", "contentHash": "fixture-hash",
              "totalLines": 600, "artifactId": None, "contextAvailable": False, "reasonCode": "SOURCE_CONTEXT_UNAVAILABLE"} for i in range(100)]
    items, display = [], {}
    # 字段本身保留完整，padding 位于公开展示正文；每项具有独立 ID/定位/引用。
    text = "local-evidence %_\\ 中文 " + "x" * (target_bytes // count)
    for i in range(count):
        item_id = identity(tag + "/item/" + str(i))
        file = files[i % 98]
        manual, unlocated = i % 10 == 0, i % 19 == 0
        state = ("PENDING_REVIEW", "TO_FIX", "EXCLUDED")[i % 3]
        original = {"riskLevel": ("HIGH", "MEDIUM", "LOW", "UNKNOWN")[i % 4], "findingKind": "API",
                    "description": f"AVX source fixture {i} _mm256_add_ps", "hiddenId": "hidden-search-token",
                    "evidence": {"scannerFindingId": "scanner-" + str(i)}}
        item = {"id": item_id, "origin": "MANUAL" if manual else "SCANNER", "sourceType": None if manual else "KB_FINDING",
                "sourceRunId": identity(tag + "/scan"), "sourceRefId": None if manual else identity(tag + "/ref/" + str(i)),
                "identityHash": "identity-" + str(i), "evidenceHash": "evidence-" + str(i), "originalSnapshot": original,
                "title": "条目" + str(i % 20), "titleEn": "Finding " + str(i % 20),
                "fileKey": None if unlocated and not manual else file["fileKey"],
                "relativePath": None if unlocated and not manual else file["path"], "startLine": i % 500 + 1,
                "startColumn": 1, "endLine": i % 500 + 1, "endColumn": 2, "sourceContentHash": "fixture-hash",
                "snippetHash": None, "manualDetails": {"description": "manual-body", "repairReason": "repair-body"} if manual else None,
                "decision": {"state": state, "restoreState": "TO_FIX" if state == "EXCLUDED" else None,
                             "exclusionReason": "exclude-body" if state == "EXCLUDED" else None},
                "exclusionReasonEn": "Excluded" if state == "EXCLUDED" else None, "inheritance": {}, "createdBy": None}
        items.append(item)
        display[item_id] = [{"message": text, "messageEn": "Fixed evidence " + str(i)}]
    manifest = {"projectId": project, "sourceRevisionId": source, "contextHash": "fixture-context", "mode": "STANDARD",
                "selection": {"projectId": project, "sourceRevisionId": source, "contextHash": "fixture-context", "sources": []},
                "source": {"sourceRevisionId": source, "sourceDigest": "fixture", "files": files, "reasonCode": None},
                "items": items, "baseReportId": None, "baseReviewRevision": None,
                "displayEvidence": {"catalogVersion": "report-reasons.v1", "items": display, "sources": {}}}
    return {"report": report, "project": project, "source": source, "task": task, "manifest": manifest}


def literal(value):
    if value is None:
        return "NULL"
    if isinstance(value, (int, float)):
        return str(value)
    if isinstance(value, (dict, list)):
        value = json.dumps(value, ensure_ascii=False)
    return "'" + str(value).replace("'", "''") + "'"


def sql(data):
    q = literal
    report, project, source, task = [q(data[x]) for x in ("report", "project", "source", "task")]
    actor = "(select id from users where username='admin')"
    statements = ["BEGIN;", f"insert into projects(id,name,stage,status,created_by) values({project},'query fixture','PROJECT_CREATED','ACTIVE',{actor});",
        f"insert into source_revisions(id,project_id,revision_type,is_active,created_by) values({source},{project},'ARCHIVE',true,{actor});",
        f"insert into tasks(id,project_id,type,status,input_snapshot,created_by) values({task},{project},'REPORT_GENERATE','SUCCEEDED','{{}}',{actor});",
        f"insert into reports(id,project_id,source_revision_id,task_id,report_type,status,title,summary,generated_by) values({report},{project},{source},{task},'EVALUATION','SUCCEEDED','query fixture','{{}}',{actor});",
        f"insert into report_review_runs(report_id,project_id,source_revision_id,mode,context_hash,manifest,configuration_user_id,generation_sequence,publish_state,active) values({report},{project},{source},'STANDARD','fixture-context',{q(data['manifest'])}::jsonb,{actor},1,'CURRENT',false);",
        f"insert into report_review_drafts(report_id,writable) values({report},true);"]
    mapping = {"id": "id", "origin": "origin", "source_type": "sourceType", "source_run_id": "sourceRunId", "source_ref_id": "sourceRefId",
               "identity_hash": "identityHash", "evidence_hash": "evidenceHash", "original_snapshot": "originalSnapshot", "title": "title", "title_en": "titleEn",
               "file_key": "fileKey", "relative_path": "relativePath", "start_line": "startLine", "end_line": "endLine", "start_column": "startColumn",
               "end_column": "endColumn", "source_content_hash": "sourceContentHash", "manual_details": "manualDetails", "inheritance": "inheritance"}
    for item in data["manifest"]["items"]:
        values = [q(item[key]) for key in mapping.values()]
        values += [report, actor, q(item["decision"]["state"]), q(item["decision"]["restoreState"]), q(item["decision"]["exclusionReason"]), q(item["exclusionReasonEn"])]
        columns = list(mapping) + ["report_id", "created_by", "review_state", "restore_state", "exclusion_reason", "exclusion_reason_en"]
        statements.append("insert into report_review_items(" + ",".join(columns) + ") values(" + ",".join(values) + ");")
    for file in data["manifest"]["source"]["files"]:
        statements.append(f"insert into report_file_contexts(report_id,source_revision_id,file_key,relative_path,content_hash,total_lines,context_available,unavailable_reason) values({report},{source},{q(file['fileKey'])},{q(file['path'])},'fixture-hash',600,false,'SOURCE_CONTEXT_UNAVAILABLE');")
    statements.append("COMMIT;")
    return "\n".join(statements)
