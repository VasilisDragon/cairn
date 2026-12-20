import fs from 'node:fs';
import path from 'node:path';

// Loading fixtures can throw before a report exists. Keep parser excerpts
// and filesystem diagnostics out of command output.
export async function prepareFirstCallReport(build, ...args) {
  try {
    return await build(...args);
  } catch {
    process.stderr.write('advisor_report_preparation_failed\n');
    process.exit(1);
  }
}

// Only the fixed artifact names belong in terminal output. Both the configured
// report directory and filesystem errors can include private paths.
export function writeFirstCallReports(directory, name, report, markdown) {
  try {
    fs.mkdirSync(directory, { recursive: true });
    fs.writeFileSync(path.join(directory, name + '.json'), JSON.stringify(report, null, 2) + '\n');
    fs.writeFileSync(path.join(directory, name + '.md'), markdown);
  } catch {
    process.stderr.write(name + ': public_report_write_failed\n');
    process.exit(1);
  }
  process.stdout.write(name + ': wrote ' + name + '.json and ' + name + '.md\n');
  if (!report.ok) process.stderr.write(name + ': blocked\n');
}
