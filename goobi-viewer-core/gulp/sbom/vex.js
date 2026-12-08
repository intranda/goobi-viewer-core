/*
VEX document (CycloneDX 1.6) for the release SBOM: states, for every
vulnerability that dependency-suppression.xml (repository root) suppresses, why
the Goobi viewer is not affected - or until when a known risk is accepted.

Source of each statement:
  - state and justification: the "analysis:" line that starts the <notes> of
    every <suppress> entry (see gulp/dependencySuppressions.js),
  - detail: the comment directly above the entry,
  - affected components: the components of the release SBOM whose purl the
    entry's packageUrl selector matches, the way dependency-check matches it
    (case-insensitive, purl qualifiers such as ?type=jar ignored).
Entries that match no component of the release SBOM (build-time npm packages,
filePath selectors) are left out; the CLI lists them.

Findings that are not suppressed do not appear: the VEX states only decisions.
The script needs no npm packages, so that it runs in a bare Node container.

    node gulp/sbom/vex.js --suppressions <dependency-suppression.xml> --sbom <release SBOM> --out <file>
*/
const crypto = require('crypto');
const fs = require('fs');
const path = require('path');
const { parseAnalysisLine } = require('../dependencySuppressions');

const SPEC_VERSION = '1.6';

// Comments are matched as a whole so that a <suppress> mentioned inside one is not taken for an entry.
const TOKEN = /<!--([\s\S]*?)-->|<suppress\b([^>]*)>([\s\S]*?)<\/suppress>/g;

function unescapeXml(text) {
    return text.replace(/&lt;/g, '<').replace(/&gt;/g, '>').replace(/&quot;/g, '"').replace(/&apos;/g, "'").replace(/&amp;/g, '&');
}

function normalizeSpace(text) {
    return text.replace(/\s+/g, ' ').trim();
}

function parseBlock(attributes, body, comment) {
    const notes = /<notes>\s*(?:<!\[CDATA\[([\s\S]*?)\]\]>|([\s\S]*?))\s*<\/notes>/.exec(body);
    const selector = /<(packageUrl|filePath|gav|cpe)(\s+regex="true")?\s*>([\s\S]*?)<\/\1>/.exec(body);
    const until = /\buntil="([^"]*)"/.exec(attributes);
    const ids = [];
    const idPattern = /<(cve|vulnerabilityName)>([\s\S]*?)<\/\1>/g;
    for (let m = idPattern.exec(body); m; m = idPattern.exec(body)) {
        ids.push(unescapeXml(m[2].trim()));
    }
    return {
        comment,
        analysis: parseAnalysisLine(notes ? notes[1] || notes[2] : ''),
        selector: selector ? { kind: selector[1], regex: Boolean(selector[2]), value: unescapeXml(selector[3].trim()) } : null,
        until: until ? until[1] : undefined,
        ids,
    };
}

/**
 * Returns the <suppress> entries of a suppression file in document order, each
 * with the comment that stands directly above it (null if there is none).
 */
function parseSuppressionBlocks(xmlText) {
    const blocks = [];
    let lastComment = null;
    let lastEnd = 0;
    TOKEN.lastIndex = 0;
    for (let m = TOKEN.exec(xmlText); m; m = TOKEN.exec(xmlText)) {
        const adjacent = xmlText.slice(lastEnd, m.index).trim() === '';
        if (m[1] !== undefined) {
            lastComment = normalizeSpace(m[1]);
        } else {
            blocks.push(parseBlock(m[2], m[3], adjacent ? lastComment : null));
            lastComment = null;
        }
        lastEnd = TOKEN.lastIndex;
    }
    return blocks;
}

function purlWithoutQualifiers(purl) {
    return purl.split('#')[0].split('?')[0];
}

function matchingComponents(selector, components) {
    if (!selector || selector.kind !== 'packageUrl') {
        return [];
    }
    const matches = selector.regex
        ? (purl) => new RegExp(selector.value, 'i').test(purl)
        : (purl) => purl.toLowerCase() === selector.value.toLowerCase();
    return components.filter((c) => c.purl && matches(purlWithoutQualifiers(c.purl)));
}

function sourceOf(id) {
    if (id.startsWith('CVE-')) {
        return { name: 'NVD', url: `https://nvd.nist.gov/vuln/detail/${id}` };
    }
    if (id.startsWith('GHSA-')) {
        return { name: 'GitHub', url: `https://github.com/advisories/${id}` };
    }
    return undefined;
}

function analysisOf(block) {
    const { state, justification, acceptedUntil } = block.analysis;
    const analysis = { state };
    if (justification) {
        analysis.justification = justification;
    }
    const comment = block.comment || '';
    analysis.detail = acceptedUntil ? `Accepted until ${acceptedUntil}. ${comment}`.trim() : comment;
    return analysis;
}

/**
 * Builds the VEX document for a release SBOM. Returns { bom, unmatched }:
 * unmatched lists the selectors of entries that apply to no component.
 */
function buildVex({ suppressionsXml, releaseBom }) {
    if (!releaseBom || !releaseBom.serialNumber) {
        throw new Error('release SBOM has no serialNumber to link the VEX statements to');
    }
    const bomLink = `urn:cdx:${releaseBom.serialNumber.replace(/^urn:uuid:/, '')}/${releaseBom.version || 1}#`;
    const components = releaseBom.components || [];
    const vulnerabilities = [];
    const unmatched = [];
    for (const block of parseSuppressionBlocks(suppressionsXml)) {
        const affected = matchingComponents(block.selector, components);
        if (affected.length === 0 || !block.analysis) {
            unmatched.push(block.selector ? block.selector.value : '(no selector)');
            continue;
        }
        for (const id of block.ids) {
            const vulnerability = { id };
            const source = sourceOf(id);
            if (source) {
                vulnerability.source = source;
            }
            vulnerability.analysis = analysisOf(block);
            vulnerability.affects = affected.map((c) => ({ ref: bomLink + c['bom-ref'] }));
            vulnerabilities.push(vulnerability);
        }
    }
    const bom = {
        bomFormat: 'CycloneDX',
        specVersion: SPEC_VERSION,
        serialNumber: `urn:uuid:${crypto.randomUUID()}`,
        version: 1,
        metadata: {
            timestamp: new Date().toISOString(),
            component: releaseBom.metadata && releaseBom.metadata.component,
        },
        vulnerabilities,
    };
    return { bom, unmatched };
}

function parseArgs(argv) {
    const args = {};
    for (let i = 0; i < argv.length; i += 2) {
        if (!argv[i].startsWith('--') || argv[i + 1] === undefined) {
            throw new Error(`unexpected argument: ${argv[i]}`);
        }
        args[argv[i].slice(2)] = argv[i + 1];
    }
    for (const name of ['suppressions', 'sbom', 'out']) {
        if (!args[name]) {
            throw new Error(`--${name} is missing`);
        }
    }
    return args;
}

function readFile(file) {
    if (!fs.existsSync(file)) {
        throw new Error(`file not found: ${file}`);
    }
    return fs.readFileSync(file, 'utf8');
}

if (require.main === module) {
    try {
        const args = parseArgs(process.argv.slice(2));
        const { bom, unmatched } = buildVex({
            suppressionsXml: readFile(args.suppressions),
            releaseBom: JSON.parse(readFile(args.sbom)),
        });
        fs.mkdirSync(path.dirname(path.resolve(args.out)), { recursive: true });
        fs.writeFileSync(args.out, JSON.stringify(bom, null, 2) + '\n');
        console.log(`VEX written: ${args.out} (${bom.vulnerabilities.length} statements)`);
        unmatched.forEach((selector) => console.log(`  no component in the release SBOM for: ${selector}`));
    } catch (e) {
        console.error(`VEX: ${e.message}`);
        process.exit(1);
    }
}

module.exports = { buildVex, parseSuppressionBlocks };
