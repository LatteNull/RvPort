package cn.rvport.backend.artifact;

import static cn.rvport.backend.jooq.tables.StoredArtifacts.STORED_ARTIFACTS;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.jooq.DSLContext;
import org.jooq.JSONB;
import org.springframework.stereotype.Repository;

@Repository
public class StoredArtifactRepository {

    private static final TypeReference<Map<String, Object>> MAP_TYPE = new TypeReference<>() {
    };

    private final DSLContext dsl;
    private final ObjectMapper objectMapper;

    public StoredArtifactRepository(DSLContext dsl, ObjectMapper objectMapper) {
        this.dsl = dsl;
        this.objectMapper = objectMapper;
    }

    public Optional<StoredArtifactView> findById(UUID artifactId) {
        return dsl.selectFrom(STORED_ARTIFACTS)
                .where(STORED_ARTIFACTS.ID.eq(artifactId))
                .fetchOptional(record -> StoredArtifactView.from(record, jsonbToMap(record.getSummary())));
    }

    public Optional<StoredArtifactView> findByOwner(StoredArtifactOwnerType ownerType, UUID ownerId, String artifactType) {
        return dsl.selectFrom(STORED_ARTIFACTS)
                .where(STORED_ARTIFACTS.OWNER_TYPE.eq(ownerType.name())
                        .and(STORED_ARTIFACTS.OWNER_ID.eq(ownerId))
                        .and(STORED_ARTIFACTS.ARTIFACT_TYPE.eq(artifactType)))
                .fetchOptional(record -> StoredArtifactView.from(record, jsonbToMap(record.getSummary())));
    }

    public List<StoredArtifactView> listByOwner(StoredArtifactOwnerType ownerType, UUID ownerId) {
        return dsl.selectFrom(STORED_ARTIFACTS)
                .where(STORED_ARTIFACTS.OWNER_TYPE.eq(ownerType.name())
                        .and(STORED_ARTIFACTS.OWNER_ID.eq(ownerId)))
                .orderBy(STORED_ARTIFACTS.CREATED_AT.desc(), STORED_ARTIFACTS.ARTIFACT_TYPE.asc())
                .fetch(record -> StoredArtifactView.from(record, jsonbToMap(record.getSummary())));
    }

    public StoredArtifactView upsert(
            UUID id,
            UUID projectId,
            UUID taskId,
            StoredArtifactOwnerType ownerType,
            UUID ownerId,
            String artifactType,
            String bucket,
            String objectKey,
            String contentType,
            long sizeBytes,
            String sha256,
            Map<String, ?> summary
    ) {
        var record = dsl.insertInto(STORED_ARTIFACTS)
                .set(STORED_ARTIFACTS.ID, id)
                .set(STORED_ARTIFACTS.PROJECT_ID, projectId)
                .set(STORED_ARTIFACTS.TASK_ID, taskId)
                .set(STORED_ARTIFACTS.OWNER_TYPE, ownerType.name())
                .set(STORED_ARTIFACTS.OWNER_ID, ownerId)
                .set(STORED_ARTIFACTS.ARTIFACT_TYPE, artifactType)
                .set(STORED_ARTIFACTS.BUCKET, bucket)
                .set(STORED_ARTIFACTS.OBJECT_KEY, objectKey)
                .set(STORED_ARTIFACTS.CONTENT_TYPE, contentType)
                .set(STORED_ARTIFACTS.SIZE_BYTES, sizeBytes)
                .set(STORED_ARTIFACTS.SHA256, sha256)
                .set(STORED_ARTIFACTS.SUMMARY, toJsonb(summary))
                .onConflict(STORED_ARTIFACTS.OWNER_TYPE, STORED_ARTIFACTS.OWNER_ID, STORED_ARTIFACTS.ARTIFACT_TYPE)
                .doUpdate()
                .set(STORED_ARTIFACTS.TASK_ID, taskId)
                .set(STORED_ARTIFACTS.BUCKET, bucket)
                .set(STORED_ARTIFACTS.OBJECT_KEY, objectKey)
                .set(STORED_ARTIFACTS.CONTENT_TYPE, contentType)
                .set(STORED_ARTIFACTS.SIZE_BYTES, sizeBytes)
                .set(STORED_ARTIFACTS.SHA256, sha256)
                .set(STORED_ARTIFACTS.SUMMARY, toJsonb(summary))
                .set(STORED_ARTIFACTS.CREATED_AT, OffsetDateTime.now())
                .returning()
                .fetchOne();
        return StoredArtifactView.from(record, jsonbToMap(record.getSummary()));
    }

    public void delete(UUID artifactId) {
        dsl.deleteFrom(STORED_ARTIFACTS)
                .where(STORED_ARTIFACTS.ID.eq(artifactId))
                .execute();
    }

    /** 版本化产物只允许首次插入；并发重放返回已有记录，由服务校验内容身份。 */
    public StoredArtifactView insertImmutable(UUID id,StoredArtifactCreateCommand command,ObjectStoragePutResult put,String hash) {
        dsl.insertInto(STORED_ARTIFACTS)
                .set(STORED_ARTIFACTS.ID,id).set(STORED_ARTIFACTS.PROJECT_ID,command.projectId())
                .set(STORED_ARTIFACTS.TASK_ID,command.taskId()).set(STORED_ARTIFACTS.OWNER_TYPE,command.ownerType().name())
                .set(STORED_ARTIFACTS.OWNER_ID,command.ownerId()).set(STORED_ARTIFACTS.ARTIFACT_TYPE,command.artifactType())
                .set(STORED_ARTIFACTS.BUCKET,put.bucket()).set(STORED_ARTIFACTS.OBJECT_KEY,put.objectKey())
                .set(STORED_ARTIFACTS.CONTENT_TYPE,put.contentType()).set(STORED_ARTIFACTS.SIZE_BYTES,put.sizeBytes())
                .set(STORED_ARTIFACTS.SHA256,hash).set(STORED_ARTIFACTS.SUMMARY,toJsonb(command.summary()))
                .onConflict(STORED_ARTIFACTS.OWNER_TYPE,STORED_ARTIFACTS.OWNER_ID,STORED_ARTIFACTS.ARTIFACT_TYPE).doNothing().execute();
        return findByOwner(command.ownerType(),command.ownerId(),command.artifactType()).orElseThrow();
    }

    public void deleteByProject(UUID projectId) {
        dsl.deleteFrom(STORED_ARTIFACTS)
                .where(STORED_ARTIFACTS.PROJECT_ID.eq(projectId))
                .execute();
    }

    /** 按 owner 全量删除（验证复活重试清旧产物：重跑产物以最后一次为准）。 */
    public int deleteByOwner(StoredArtifactOwnerType ownerType, UUID ownerId) {
        return dsl.deleteFrom(STORED_ARTIFACTS)
                .where(STORED_ARTIFACTS.OWNER_TYPE.eq(ownerType.name())
                        .and(STORED_ARTIFACTS.OWNER_ID.eq(ownerId)))
                .execute();
    }

    private JSONB toJsonb(Map<String, ?> value) {
        try {
            return JSONB.valueOf(objectMapper.writeValueAsString(value == null ? Map.of() : value));
        } catch (JsonProcessingException ex) {
            throw new IllegalArgumentException("Artifact summary is not JSON serializable", ex);
        }
    }

    private Map<String, Object> jsonbToMap(JSONB jsonb) {
        if (jsonb == null || jsonb.data() == null) {
            return Map.of();
        }
        try {
            return objectMapper.readValue(jsonb.data(), MAP_TYPE);
        } catch (Exception ex) {
            return Map.of();
        }
    }
}
