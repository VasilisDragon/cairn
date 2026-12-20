#!/usr/bin/env node
import path from 'node:path';
import process from 'node:process';
import { prepareFirstCallReport, writeFirstCallReports } from './advisor-report-writer.js';

import {
  DEFAULT_ADVISOR_DRY_RUN_FIXTURE_DIR,
  DEFAULT_ADVISOR_FIRST_CALL_RESPONSE_DIR,
  buildAdvisorFirstCallReplayReport,
  renderAdvisorFirstCallReplayReport,
} from '../src/advisor/dry_run_calibration.js';

const ROOT = process.cwd();
const REPORT_DIR = path.resolve(process.env.MCBOT_BASELINE_REPORT_ROOT || path.join(ROOT, 'reports'));

const fixtureDir = process.env.MCBOT_ADVISOR_DRY_RUN_FIXTURE_DIR || DEFAULT_ADVISOR_DRY_RUN_FIXTURE_DIR;
const responseDir = process.env.MCBOT_ADVISOR_FIRST_CALL_RESPONSE_DIR || DEFAULT_ADVISOR_FIRST_CALL_RESPONSE_DIR;
const requireCompleteResponses = process.env.MCBOT_ADVISOR_FIRST_CALL_REQUIRE_RESPONSES === '1';
const requireResponseMetrics = process.env.MCBOT_ADVISOR_FIRST_CALL_REQUIRE_RESPONSE_METRICS === '1';
const report = await prepareFirstCallReport(buildAdvisorFirstCallReplayReport, undefined, {
  fixtureDir,
  responseDir,
  requireCompleteResponses,
  requireResponseMetrics,
});

writeFirstCallReports(REPORT_DIR, 'advisor-first-call-replay', report, renderAdvisorFirstCallReplayReport(report));
process.exit(report.ok ? 0 : 1);
