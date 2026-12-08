/*
Analysis line of the entries in dependency-suppression.xml (repository root).

Every <suppress> entry starts its <notes> with one machine-readable line that
classifies the decision in the CycloneDX vulnerability-analysis vocabulary:

    analysis: false_positive
    analysis: not_affected / <justification>
    analysis: exploitable / accepted until YYYY-MM-DD   (plus until="YYYY-MM-DDZ" on <suppress>)

The line makes the suppressions the source of the VEX document (sbom/vex.js)
and lets the release check tell real accepted risks from scanner noise. The
header comment of dependency-suppression.xml documents the format for the
people who edit it; the Jest test in __tests__ runs checkSuppressions() on the
checked-in file, so a malformed entry fails the build.
*/
const STATES = ['false_positive', 'not_affected', 'exploitable'];

const JUSTIFICATIONS = [
    'code_not_present',
    'code_not_reachable',
    'requires_configuration',
    'requires_dependency',
    'requires_environment',
    'protected_by_compiler',
    'protected_at_runtime',
    'protected_at_perimeter',
    'protected_by_mitigating_control',
];

const ACCEPTED_UNTIL = /^accepted until (\d{4}-\d{2}-\d{2})$/;

/**
 * Parses the first non-empty line of a <notes> text.
 * Returns { state, justification? , acceptedUntil? } with the raw values, or
 * null when that line is not an analysis line. Values are not validated here.
 */
function parseAnalysisLine(notes) {
    const first = String(notes || '').split('\n').map((line) => line.trim()).find((line) => line !== '');
    if (!first || !first.startsWith('analysis:')) {
        return null;
    }
    const [state, detail] = first.slice('analysis:'.length).split('/').map((part) => part.trim());
    const result = { state };
    if (detail !== undefined) {
        const accepted = ACCEPTED_UNTIL.exec(detail);
        if (state === 'exploitable' && accepted) {
            result.acceptedUntil = accepted[1];
        } else {
            result.justification = detail;
        }
    }
    return result;
}

function textOf(node) {
    if (node === undefined) {
        return undefined;
    }
    return typeof node === 'object' ? node._Data : node;
}

function describe(entry, index) {
    const target = textOf(entry.packageUrl) || textOf(entry.filePath) || textOf(entry.gav) || '?';
    const ids = [].concat(entry.cve || [], entry.vulnerabilityName || []).map(textOf).join(', ');
    return `suppress #${index + 1} (${target}${ids ? ' ' + ids : ''})`;
}

function problemOf(entry) {
    const analysis = parseAnalysisLine(textOf(entry.notes));
    if (!analysis) {
        return 'notes do not start with an "analysis:" line';
    }
    const { state, justification, acceptedUntil } = analysis;
    if (!STATES.includes(state)) {
        return `unknown state "${state}", expected one of ${STATES.join(', ')}`;
    }
    if (state === 'not_affected') {
        if (!justification) {
            return 'not_affected needs a justification';
        }
        if (!JUSTIFICATIONS.includes(justification)) {
            return `unknown justification "${justification}", expected one of ${JUSTIFICATIONS.join(', ')}`;
        }
    } else if (justification) {
        return `${state} takes no justification, found "${justification}"`;
    }
    if (state === 'exploitable') {
        if (!acceptedUntil) {
            return 'exploitable needs "accepted until YYYY-MM-DD"';
        }
        const until = entry._Attribs && entry._Attribs.until;
        if (!until) {
            return 'exploitable needs an until attribute on <suppress>';
        }
        if (until !== acceptedUntil + 'Z') {
            return `until="${until}" does not match "accepted until ${acceptedUntil}"`;
        }
    }
    return null;
}

/**
 * Checks every <suppress> entry of a dependency-check suppression file.
 * Returns one message per faulty entry, empty when all entries are valid.
 */
function checkSuppressions(xmlText) {
    // Required here, not at the top: the VEX script uses parseAnalysisLine() in a
    // container without node_modules.
    const XML = require('pixl-xml');
    const doc = XML.parse(xmlText, { preserveAttributes: true });
    const entries = XML.alwaysArray(doc.suppress || []);
    const errors = [];
    entries.forEach((entry, index) => {
        const problem = problemOf(entry);
        if (problem) {
            errors.push(`${describe(entry, index)}: ${problem}`);
        }
    });
    return errors;
}

module.exports = { STATES, JUSTIFICATIONS, parseAnalysisLine, checkSuppressions };
