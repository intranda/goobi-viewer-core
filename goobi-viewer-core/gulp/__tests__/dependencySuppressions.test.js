/**
 * Tests for the analysis line in dependency-suppression.xml
 * (gulp/dependencySuppressions.js): the parser on single lines, the checker on
 * small fixture documents, and the checked-in file itself.
 */
const fs = require('fs');
const path = require('path');
const { parseAnalysisLine, checkSuppressions, STATES, JUSTIFICATIONS } = require('../dependencySuppressions');

// __dirname is <repo>/goobi-viewer-core/gulp/__tests__; the repository root is three levels up.
const repoRoot = path.join(__dirname, '..', '..', '..');

function suppressions(...entries) {
    return '<?xml version="1.0" encoding="UTF-8"?>\n'
        + '<suppressions xmlns="https://jeremylong.github.io/DependencyCheck/dependency-suppression.1.3.xsd">\n'
        + entries.join('\n')
        + '\n</suppressions>\n';
}

function entry(notes, { until, cve = 'CVE-2024-0001', packageUrl = '^pkg:npm/example@.*$' } = {}) {
    const attr = until ? ` until="${until}"` : '';
    return `<suppress${attr}>\n<notes><![CDATA[\n${notes}\n]]></notes>\n`
        + `<packageUrl regex="true">${packageUrl}</packageUrl>\n<cve>${cve}</cve>\n</suppress>`;
}

describe('vocabulary', () => {
    test('lists exactly the CycloneDX analysis states used here', () => {
        expect(STATES).toEqual(['false_positive', 'not_affected', 'exploitable']);
    });

    test('lists exactly the CycloneDX justifications', () => {
        expect(JUSTIFICATIONS).toEqual([
            'code_not_present', 'code_not_reachable', 'requires_configuration', 'requires_dependency',
            'requires_environment', 'protected_by_compiler', 'protected_at_runtime', 'protected_at_perimeter',
            'protected_by_mitigating_control',
        ]);
    });
});

describe('parseAnalysisLine', () => {
    test('accepts the three allowed forms', () => {
        expect(parseAnalysisLine('\n analysis: false_positive\n file name: x')).toEqual({ state: 'false_positive' });
        expect(parseAnalysisLine('analysis: not_affected / code_not_present'))
            .toEqual({ state: 'not_affected', justification: 'code_not_present' });
        expect(parseAnalysisLine('analysis: exploitable / accepted until 2027-01-31'))
            .toEqual({ state: 'exploitable', acceptedUntil: '2027-01-31' });
    });

    test('returns null without an analysis line', () => {
        expect(parseAnalysisLine('file name: x')).toBeNull();
    });

    test('returns null when the analysis line is not the first non-empty line', () => {
        expect(parseAnalysisLine('file name: x\nanalysis: false_positive')).toBeNull();
    });
});

describe('checkSuppressions', () => {
    test('accepts valid entries of all three states', () => {
        const xml = suppressions(
            entry('analysis: false_positive'),
            entry('analysis: not_affected / code_not_reachable'),
            entry('analysis: exploitable / accepted until 2027-01-31', { until: '2027-01-31Z' }),
        );
        expect(checkSuppressions(xml)).toEqual([]);
    });

    test('rejects an entry without analysis line and names it', () => {
        const errors = checkSuppressions(suppressions(entry('file name: x', { cve: 'CVE-2024-4068' })));
        expect(errors).toHaveLength(1);
        expect(errors[0]).toMatch(/#1/);
        expect(errors[0]).toMatch(/CVE-2024-4068/);
    });

    test('rejects unknown state and unknown justification', () => {
        expect(checkSuppressions(suppressions(entry('analysis: not_afected')))).toHaveLength(1);
        expect(checkSuppressions(suppressions(entry('analysis: not_affected / because')))).toHaveLength(1);
    });

    test('rejects not_affected without justification', () => {
        expect(checkSuppressions(suppressions(entry('analysis: not_affected')))).toHaveLength(1);
    });

    test('rejects a justification on false_positive', () => {
        expect(checkSuppressions(suppressions(entry('analysis: false_positive / code_not_present')))).toHaveLength(1);
    });

    test('rejects exploitable without until attribute or with a different date', () => {
        expect(checkSuppressions(suppressions(entry('analysis: exploitable / accepted until 2027-01-31'))))
            .toHaveLength(1);
        expect(checkSuppressions(suppressions(
            entry('analysis: exploitable / accepted until 2027-01-31', { until: '2027-02-01Z' }),
        ))).toHaveLength(1);
    });

    test('rejects exploitable without accepted-until date', () => {
        expect(checkSuppressions(suppressions(entry('analysis: exploitable', { until: '2027-01-31Z' }))))
            .toHaveLength(1);
    });

    test('reports each faulty entry separately', () => {
        const errors = checkSuppressions(suppressions(
            entry('analysis: false_positive'),
            entry('analysis: wrong'),
            entry('file name: y'),
        ));
        expect(errors).toHaveLength(2);
        expect(errors[0]).toMatch(/#2/);
        expect(errors[1]).toMatch(/#3/);
    });

    test('the shipped dependency-suppression.xml is valid', () => {
        const xml = fs.readFileSync(path.join(repoRoot, 'dependency-suppression.xml'), 'utf8');
        expect(checkSuppressions(xml)).toEqual([]);
    });
});
