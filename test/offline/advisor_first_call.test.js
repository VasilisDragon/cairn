import test from 'node:test';
import assert from 'node:assert/strict';
import { spawnSync } from 'node:child_process';
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

import {
  buildAdvisorFirstCallCaptureRunPlan,
  renderAdvisorFirstCallCaptureRun,
  runAdvisorFirstCallCapture,
  sanitizeAdvisorFirstCallCaptureRunPublicReport,
} from '../../src/advisor/first_call_capture_run.js';
import {
  buildAdvisorFirstCallReplayReport,
  DEFAULT_ADVISOR_F3_CALIBRATION_READINESS,
  loadAdvisorDryRunFixtures,
  renderAdvisorFirstCallReplayReport,
} from '../../src/advisor/dry_run_calibration.js';

const ROOT = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..', '..');

test('collapsed advisor first-call dry plan stays no-api and points to the unified scripts', () => {
  const report = sanitizeAdvisorFirstCallCaptureRunPublicReport(buildAdvisorFirstCallCaptureRunPlan({}, {
    root: ROOT,
    responseDir: 'data/does-not-exist-advisor-first-call-responses',
    captureGuard: {
      ok: true,
      captureVisibility: {
        ignoredByGit: true,
        trackedCaptureFileCount: 0,
        visibleUntrackedCaptureFileCount: 0,
      },
      failures: [],
    },
  }));
  const markdown = renderAdvisorFirstCallCaptureRun({ ...report, title: 'Advisor First Call' });

  assert.equal(report.ok, true);
  assert.equal(report.noApiCall, true);
  assert.equal(report.status, 'capture_execution_not_requested');
  assert.equal(report.executeRequested, false);
  assert.equal(report.readyToExecute, false);
  assert.equal(report.requestCount, 1);
  assert.deepEqual(report.requestIds, ['recorded_live_smoke_observe']);
  assert.equal(report.commands.dryRunPlan, 'npm run advisor:first-call');
  assert.equal(report.commands.replay, 'npm run advisor:replay');
  assert.equal(report.commands.finalGuard, 'npm run advisor:response-capture-guard');
  assert.equal(report.runtimeRequestPayloadOmitted, true);
  assert.match(markdown, /# Advisor First Call/);
  assert.doesNotMatch(JSON.stringify(report) + markdown, /rawResponse|DEEPSEEK_API_KEY|sk-test-secret/);
});

test('collapsed advisor first-call CLI writes public reports without DeepSeek opt-in', () => {
  const env = {
    ...process.env,
    DEEPSEEK_API_KEY: 'sk-test-secret-value',
  };
  delete env.MCBOT_ALLOW_DEEPSEEK;

  const result = spawnSync(process.execPath, ['scripts/advisor-first-call.js'], {
    cwd: ROOT,
    env,
    encoding: 'utf8',
    timeout: 10000,
  });

  assert.equal(result.status, 0);
  assert.equal(result.stderr, '');
  assert.match(result.stdout, /advisor-first-call: wrote/);

  const jsonPath = path.join(ROOT, 'reports', 'advisor-first-call.json');
  const mdPath = path.join(ROOT, 'reports', 'advisor-first-call.md');
  const json = JSON.parse(fs.readFileSync(jsonPath, 'utf8'));
  const markdown = fs.readFileSync(mdPath, 'utf8');
  const serialized = JSON.stringify(json) + '\n' + markdown;

  assert.equal(json.noApiCall, true);
  assert.equal(json.executeRequested, false);
  assert.equal(json.readyToExecute, false);
  assert.equal(json.requestCount, 1);
  assert.match(markdown, /Advisor First Call/);
  assert.doesNotMatch(serialized, /sk-test-secret-value|DEEPSEEK_API_KEY|rawResponse/);
});

test('advisor F3 calibration CLI writes a no-api multi-response plan by default', () => {
  const responseDir = fs.mkdtempSync(path.join(os.tmpdir(), 'mcbot-f3-responses-'));
  const env = {
    ...process.env,
    MCBOT_ADVISOR_F3_RESPONSE_DIR: responseDir,
    DEEPSEEK_API_KEY: 'sk-test-secret-value',
  };
  delete env.MCBOT_ALLOW_DEEPSEEK;

  const result = spawnSync(process.execPath, ['scripts/advisor-f3-calibration.js'], {
    cwd: ROOT,
    env,
    encoding: 'utf8',
    timeout: 10000,
  });

  assert.equal(result.status, 0);
  assert.equal(result.stderr, '');
  assert.match(result.stdout, /advisor-f3-calibration: wrote/);

  const jsonPath = path.join(ROOT, 'reports', 'advisor-f3-calibration.json');
  const replayPath = path.join(ROOT, 'reports', 'advisor-f3-replay.json');
  const json = JSON.parse(fs.readFileSync(jsonPath, 'utf8'));
  const replay = JSON.parse(fs.readFileSync(replayPath, 'utf8'));
  const serialized = JSON.stringify(json) + '\n' + JSON.stringify(replay);

  assert.equal(json.noApiCall, true);
  assert.equal(json.executeRequested, false);
  assert.equal(json.profile, 'f3_five_response_calibration');
  assert.ok(json.requestCount >= 5);
  assert.equal(replay.noApiCall, true);
  assert.equal(replay.status, 'pending_model_responses');
  assert.ok(replay.expectedCount >= 5);
  assert.doesNotMatch(serialized, /sk-test-secret-value|DEEPSEEK_API_KEY|rawResponse/);
});

function fakeCapture(t) {
  const responseDir = fs.mkdtempSync(path.join(os.tmpdir(), 'private-marker-'));
  t.after(() => fs.rmSync(responseDir, { recursive: true, force: true }));
  const { fixtures } = loadAdvisorDryRunFixtures();
  return {
    responseDir,
    env: { MCBOT_ALLOW_DEEPSEEK: '1', DEEPSEEK_API_KEY: 'fake-only', DEEPSEEK_MODEL: 'private-marker' },
    execute: true,
    captureConfirmed: true,
    overwrite: true,
    captureGuard: { ok: true },
    complete: async (_messages, _options, { id }) => ({
      content: fixtures.find((fixture) => fixture.id === id).rawResponse,
      responseMetrics: { latencyMs: 12, totalTokens: 34, source: 'private-marker', model: 'private-marker' },
    }),
  };
}

test('a failed first-call attempt never replaces good evidence or publishes failure text', async (t) => {
  const opts = fakeCapture(t);
  const file = path.join(opts.responseDir, 'responses.template.json');
  const good = await runAdvisorFirstCallCapture(opts);
  assert.equal(good.ok, true, JSON.stringify(good.failures));
  const original = fs.readFileSync(file, 'utf8');
  const replay = buildAdvisorFirstCallReplayReport(undefined, { responseDir: opts.responseDir, requireResponseMetrics: true });
  assert.equal(replay.ok, true);
  assert.equal(replay.summary.responseMetrics.tokenUsage.totalTokens, 34);
  assert.doesNotMatch(JSON.stringify(replay) + renderAdvisorFirstCallReplayReport(replay), /private-marker/);

  const fail = () => { throw new Error('private-marker'); };
  for (const [status, complete] of [
    ['provider_request_failed', fail],
    ['capture_processing_failed', () => ({ get content() { return fail(); } })],
    ['capture_validation_failed', () => ({ content: 'private-marker', responseMetrics: { totalTokens: -1 } })],
    ['private_response_write_failed', opts.complete],
  ]) {
    if (status === 'private_response_write_failed') t.mock.method(fs, 'renameSync', fail);
    const report = sanitizeAdvisorFirstCallCaptureRunPublicReport(await runAdvisorFirstCallCapture({ ...opts, complete }));
    assert.equal(report.ok, false);
    assert.equal(report.noApiCall, false);
    assert.equal(report.capture.status, status);
    assert.equal(report.capture.wroteResponseFile, false);
    assert.doesNotMatch(JSON.stringify(report) + renderAdvisorFirstCallCaptureRun(report), /private-marker|fake-only/);
    assert.equal(fs.readFileSync(file, 'utf8'), original);
    assert.equal(fs.readdirSync(opts.responseDir).some((name) => name.endsWith('.tmp')), false);
  }
});

test('overwrite only replaces its own response file and never ignores sibling evidence', async (t) => {
  const opts = fakeCapture(t);
  assert.equal((await runAdvisorFirstCallCapture(opts)).ok, true);
  const target = path.join(opts.responseDir, 'responses.template.json');
  const sibling = path.join(opts.responseDir, 'private-marker.json');
  const original = fs.readFileSync(target, 'utf8');
  const complete = t.mock.fn(opts.complete);
  for (const contents of [original, 'private-marker']) {
    fs.writeFileSync(sibling, contents);
    const blocked = await runAdvisorFirstCallCapture({ ...opts, complete });
    assert.equal(blocked.ok, false);
    assert.equal(blocked.noApiCall, true);
    assert.equal(complete.mock.callCount(), 0);
    assert.ok(blocked.responseInputSafety.failures.includes('additional_response_files_present'));
    assert.equal(fs.readFileSync(target, 'utf8'), original);
    assert.equal(fs.readFileSync(sibling, 'utf8'), contents);
  }
  fs.unlinkSync(sibling);
  const lateConflict = await runAdvisorFirstCallCapture({
    ...opts,
    complete: (...args) => {
      fs.writeFileSync(sibling, original);
      return opts.complete(...args);
    },
  });
  assert.equal(lateConflict.capture.status, 'additional_response_files_present');
  assert.equal(lateConflict.capture.wroteResponseFile, false);
  assert.equal(fs.readFileSync(target, 'utf8'), original);
});

test('F3 keeps all cases and rejects stale, invalid or incomplete evidence even when present', async (t) => {
  const opts = {
    ...fakeCapture(t),
    firstCallReadinessRequirements: DEFAULT_ADVISOR_F3_CALIBRATION_READINESS,
    request: { maxTokens: 4096 },
  };
  const report = await runAdvisorFirstCallCapture(opts);
  assert.equal(report.ok, true, JSON.stringify(report.strictValidationPreview));
  assert.equal(report.capture.responseCount, 7);
  const file = path.join(opts.responseDir, 'responses.template.json');
  const doc = JSON.parse(fs.readFileSync(file, 'utf8'));
  doc.responses[0].requestFingerprint = '0'.repeat(64);
  doc.responses[1].rawResponse = 'private-marker';
  doc.responses[2].rawResponse = doc.responses[0].rawResponse;
  delete doc.responses[3].responseMetrics;
  fs.writeFileSync(file, JSON.stringify(doc));
  const replay = buildAdvisorFirstCallReplayReport(undefined, {
    ...opts, requireCompleteResponses: true, requireResponseMetrics: true,
  });
  assert.equal(replay.ok, false);
  assert.equal(replay.presentCount, report.requestCount);
  assert.equal(replay.requestFingerprintMismatchCount, 1);
  assert.equal(replay.responseMetricsIncompleteCount, 1);
  assert.equal(replay.results[0].exactActionMatch, null);
  assert.equal(replay.results[1].exactActionMatch, null);
  assert.equal(replay.summary.exactActionDifferences, 1);
  assert.doesNotMatch(JSON.stringify(replay) + renderAdvisorFirstCallReplayReport(replay), /private-marker/);

  fs.writeFileSync(file, 'private-marker');
  const blocked = sanitizeAdvisorFirstCallCaptureRunPublicReport(await runAdvisorFirstCallCapture(opts));
  assert.equal(blocked.ok, false);
  assert.equal(blocked.noApiCall, true);
  assert.equal(blocked.responseOutput.failure, 'response_file_invalid');
  const malformed = buildAdvisorFirstCallReplayReport(undefined, opts);
  assert.equal(malformed.ok, false);
  assert.ok(malformed.failures.includes('response_file_invalid'));
  assert.doesNotMatch(JSON.stringify([blocked, malformed]) + renderAdvisorFirstCallCaptureRun(blocked), /private-marker/);
});

test('offline F3 blocks malformed evidence and CLI write errors omit filesystem details', (t) => {
  const { responseDir } = fakeCapture(t);
  const cwd = path.join(responseDir, 'workspace');
  const reports = path.join(cwd, 'reports');
  fs.mkdirSync(reports, { recursive: true });
  for (const name of ['advisor-dry-run', 'advisor-first-call', 'advisor-first-call-replay']) {
    fs.writeFileSync(path.join(reports, name + '.json'), '{}');
    fs.writeFileSync(path.join(reports, name + '.md'), '');
  }
  const broken = path.join(responseDir, 'private-marker.json');
  fs.writeFileSync(broken, 'private-marker');
  const run = (script, env) => spawnSync(process.execPath, [path.join(ROOT, 'scripts', script)], {
    cwd,
    encoding: 'utf8',
    env: { MCBOT_ADVISOR_DRY_RUN_FIXTURE_DIR: path.join(ROOT, 'data', 'advisor-dry-run'), ...env },
  });
  for (const script of ['advisor-first-call.js', 'advisor-first-call-replay.js', 'advisor-f3-calibration.js']) {
    for (const fixtureDir of [responseDir, broken]) {
      const result = run(script, { MCBOT_ADVISOR_DRY_RUN_FIXTURE_DIR: fixtureDir });
      assert.equal(result.status, 1);
      assert.equal(result.stdout, '');
      assert.equal(result.stderr.trim(), 'advisor_report_preparation_failed');
    }
  }
  const f3 = run('advisor-f3-calibration.js', { MCBOT_ADVISOR_F3_RESPONSE_DIR: responseDir });
  assert.equal(f3.status, 1);
  const summary = JSON.parse(fs.readFileSync(path.join(reports, 'advisor-f3-calibration.json'), 'utf8'));
  assert.equal(summary.ok, false);
  assert.equal(summary.replayStatus, 'blocked');
  assert.ok(summary.failures.includes('response_file_invalid'));
  const outputs = fs.readdirSync(reports).map((name) => fs.readFileSync(path.join(reports, name), 'utf8'));
  assert.doesNotMatch(f3.stdout + f3.stderr + outputs.join(''), /private-marker/);

  const write = run('advisor-first-call-replay.js', { MCBOT_BASELINE_REPORT_ROOT: broken });
  assert.equal(write.status, 1);
  assert.match(write.stderr, /public_report_write_failed/);
  assert.doesNotMatch(write.stdout + write.stderr, /private-marker/);
});
