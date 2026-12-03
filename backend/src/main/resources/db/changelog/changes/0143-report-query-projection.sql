--liquibase formatted sql

--changeset rvport:0143-report-query-projection
-- 派生数据可重建，原始报告、审计及确认快照保持不变。
CREATE TABLE report_query_projection_state (
    report_id uuid PRIMARY KEY REFERENCES report_review_drafts(report_id) ON DELETE CASCADE,
    schema_version integer NOT NULL,
    ready boolean NOT NULL DEFAULT false,
    file_count bigint NOT NULL DEFAULT 0
);
CREATE TABLE report_item_query_projections (
    report_id uuid NOT NULL,
    item_id uuid NOT NULL,
    display_evidence jsonb NOT NULL,
    display_evidence_origin text NOT NULL,
    search_segments text[] NOT NULL,
    risk_level text NOT NULL,
    finding_kind text NOT NULL,
    risk_rank integer NOT NULL,
    path_order bytea NOT NULL,
    title_order bytea NOT NULL,
    state_order bytea NOT NULL,
    created_order bytea NOT NULL,
    PRIMARY KEY(report_id,item_id),
    FOREIGN KEY(report_id,item_id) REFERENCES report_review_items(report_id,id) ON DELETE CASCADE
);
CREATE INDEX report_item_query_created ON report_item_query_projections(report_id,created_order,item_id);
CREATE INDEX report_item_query_path ON report_item_query_projections(report_id,path_order,item_id);

--changeset rvport:0143-report-query-invalidation splitStatements:false
CREATE FUNCTION invalidate_report_query_projection() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    -- 迁移仅增删这些内部追溯字段，不改变公开正文、理由说明、筛选或排序。
    IF TG_OP = 'UPDATE' AND
       (to_jsonb(NEW) - 'original_snapshot') = (to_jsonb(OLD) - 'original_snapshot') AND
       (CASE WHEN jsonb_typeof(NEW.original_snapshot)='object' AND jsonb_typeof(OLD.original_snapshot)='object' THEN
       (NEW.original_snapshot - ARRAY['migrationState','migrationRunId','migrationResultVersion',
          'migrationPublicationOperationId','migrationInputSourceRevisionId','migrationResultCommit']) =
       (OLD.original_snapshot - ARRAY['migrationState','migrationRunId','migrationResultVersion',
          'migrationPublicationOperationId','migrationInputSourceRevisionId','migrationResultCommit'])
       ELSE NEW.original_snapshot=OLD.original_snapshot END) THEN
        RETURN NEW;
    END IF;
    UPDATE report_query_projection_state SET ready=false
      WHERE report_id=COALESCE(NEW.report_id,OLD.report_id);
    RETURN COALESCE(NEW,OLD);
END $$;

--changeset rvport:0143-report-query-trigger
CREATE TRIGGER report_query_invalidation AFTER INSERT OR UPDATE OR DELETE ON report_review_items
    FOR EACH ROW EXECUTE FUNCTION invalidate_report_query_projection();
