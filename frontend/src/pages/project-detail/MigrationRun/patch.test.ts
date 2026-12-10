import { expect, it } from 'vitest'

import { createPatchModels } from '../components/PatchView/models'
import { groupMigrationFiles, parseMigrationPatch, summarizeMigrationPatch } from './patch'
import { parseAiMigrationResult } from './result'
import { samplePatch, sampleResult } from './testFixtures'

it('reads git binary diffs and normalizes source paths for entry matching', () => {
  const parsed = parseMigrationPatch(
    [
      'diff --git a/source/src/a.c b/source/src/a.c',
      'index 1111111..2222222 100644',
      '--- a/source/src/a.c',
      '+++ b/source/src/a.c',
      '@@ -1 +1 @@',
      '-old',
      '+new',
      'diff --git a/source/data.bin b/source/data.bin',
      'index 1111111..2222222 100644',
      'GIT binary patch',
      'literal 10',
      'encoded data',
      ''
    ].join('\n')
  )
  expect([...parsed.files.keys()]).toEqual(['src/a.c', 'data.bin'])
  expect(parsed.complete).toBe(true)
  expect(parsed.files.get('data.bin')?.at(-1)?.text).toBe('二进制文件有改动')
  expect(summarizeMigrationPatch(parsed, false).totals).toEqual({ added: 1, removed: 1 })
})

it('reads Git quoted UTF-8 paths, executable modes and renames', () => {
  const parsed = parseMigrationPatch(
    [
      'diff --git "a/source/\\344\\270\\255.c" "b/source/\\344\\270\\255.c"',
      'index 1111111..2222222 100644',
      '--- "a/source/\\344\\270\\255.c"',
      '+++ "b/source/\\344\\270\\255.c"',
      '@@ -1 +1 @@',
      '-a',
      '+b',
      'diff --git a/source/run.sh b/source/run.sh',
      'old mode 100644',
      'new mode 100755',
      'diff --git a/source/old.c b/source/new.c',
      'similarity index 100%',
      'rename from source/old.c',
      'rename to source/new.c'
    ].join('\n')
  )
  expect(parsed.complete).toBe(true)
  expect([...parsed.files.keys()]).toEqual(['中.c', 'run.sh', 'new.c'])
})

it('builds read-only Monaco inputs with original file lines for both sides and no invented context', () => {
  const { files: patch } = parseMigrationPatch(samplePatch)
  expect([...patch.keys()]).toEqual(['a/main.c', 'b/main.c'])
  const diff = createPatchModels(patch.get('a/main.c')!)
  expect(diff.original).toEqual({
    value: '@@ -1,2 +1,2 @@\nline\na_old',
    lineNumbers: [undefined, 1, 2]
  })
  expect(diff.modified).toEqual({
    value: '@@ -1,2 +1,2 @@\nline\na_new',
    lineNumbers: [undefined, 1, 2]
  })

  const separated = parseMigrationPatch(
    [
      '--- baseline/new.c',
      '+++ source/new.c',
      '@@ -31,2 +32 @@',
      ' context',
      '-removed',
      '@@ -70 +71,2 @@',
      ' nearby',
      '+added'
    ].join('\n')
  )
  const models = createPatchModels(separated.files.get('new.c')!)
  expect(models.original.lineNumbers).toEqual([undefined, 31, 32, undefined, 70])
  expect(models.modified.lineNumbers).toEqual([undefined, 32, undefined, 71, 72])
  expect(createPatchModels([{ kind: 'metadata', text: '二进制文件有改动' }]).hasCode).toBe(false)
})

it('keeps header-like code, paths with spaces and truncated hunks', () => {
  const patch = [
    '--- baseline/a b.c\t2026-11-26',
    '+++ source/a b.c\t2026-11-26',
    '@@ -1 +1,2 @@',
    '--- literal code',
    '+++ literal code'
  ].join('\r\n')
  const parsed = parseMigrationPatch(patch)
  const lines = parsed.files.get('a b.c')
  expect(lines?.slice(1)).toEqual([
    { kind: 'removed', before: 1, text: '-- literal code' },
    { kind: 'added', after: 1, text: '++ literal code' }
  ])
  expect(parsed.complete).toBe(false)
  expect(parseMigrationPatch('').files.size).toBe(0)
})

it('reports line totals only for a complete, supported patch', () => {
  const patch = parseMigrationPatch(samplePatch)
  expect(summarizeMigrationPatch(patch, false)).toEqual({
    files: [
      { path: 'a/main.c', counts: { added: 1, removed: 1 } },
      { path: 'b/main.c', counts: { added: 1, removed: 1 } }
    ],
    totals: { added: 2, removed: 2 }
  })
  expect(summarizeMigrationPatch(patch, true)).toEqual({
    files: [{ path: 'a/main.c' }, { path: 'b/main.c' }],
    totals: undefined
  })
  expect(
    summarizeMigrationPatch(parseMigrationPatch(samplePatch.slice(0, -6)), false).totals
  ).toBeUndefined()
  expect(
    summarizeMigrationPatch(parseMigrationPatch('unknown format'), false).totals
  ).toBeUndefined()
  expect(summarizeMigrationPatch(parseMigrationPatch(''), false).totals).toEqual({
    added: 0,
    removed: 0
  })
})

it('includes conclusion-only paths, de-duplicates normalized paths and leaves unlinked results reviewable', () => {
  const entries = parseAiMigrationResult(sampleResult)!.entries
  entries[0].files.push('./a/main.c', './only/result.c')
  const review = groupMigrationFiles(parseMigrationPatch(samplePatch).files, entries)
  expect(review.files.map(({ path }) => path)).toEqual(['a/main.c', 'b/main.c', 'only/result.c'])
  expect(review.files[0].conclusions).toHaveLength(1)
  expect(review.files[2].diff).toBeUndefined()
  expect(review.unlinked[0].status).toBe('PENDING')
  expect(parseAiMigrationResult(sampleResult.slice(0, 50))).toBeUndefined()
  expect(
    parseAiMigrationResult(sampleResult.replace('"expectedCount":4', '"expectedCount":5'))
  ).toBeUndefined()
})
