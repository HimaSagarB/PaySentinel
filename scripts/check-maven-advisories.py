#!/usr/bin/env python3
"""Review resolved Maven dependencies against the OSV advisory API."""
import argparse
import json
from pathlib import Path
import urllib.request

def main():
    parser = argparse.ArgumentParser()
    parser.add_argument('tree', type=Path, help='JSON output of Maven dependency:tree')
    parser.add_argument('--output', type=Path, required=True)
    args = parser.parse_args()
    root = json.loads(args.tree.read_text())
    packages = {}
    def visit(node):
        if node.get('groupId') != 'io.paysentinel' and node.get('version'):
            key = (node['groupId'], node['artifactId'], node['version'])
            packages[key] = node.get('scope')
        for child in node.get('children', []): visit(child)
    visit(root)
    ordered = sorted(packages)
    queries = [{'package': {'ecosystem': 'Maven', 'name': f'{g}:{a}'}, 'version': v}
               for g, a, v in ordered]
    request = urllib.request.Request('https://api.osv.dev/v1/querybatch',
        data=json.dumps({'queries': queries}).encode(),
        headers={'Content-Type': 'application/json'}, method='POST')
    with urllib.request.urlopen(request, timeout=120) as response:
        results = json.load(response)['results']
    if len(results) != len(ordered): raise RuntimeError('OSV response count did not match dependencies')
    findings = []
    incomplete = []
    for (group, artifact, version), result in zip(ordered, results):
        name = f'{group}:{artifact}'
        if result.get('next_page_token'): incomplete.append(name)
        for vuln in result.get('vulns', []): findings.append({'package': name, 'version': version,
                                                               'scope': packages[(group, artifact, version)],
                                                               'advisory': vuln['id']})
    report = {'source': 'https://api.osv.dev/v1/querybatch', 'ecosystem': 'Maven',
              'packagesChecked': len(ordered), 'findings': findings, 'incomplete': incomplete}
    args.output.parent.mkdir(parents=True, exist_ok=True)
    args.output.write_text(json.dumps(report, indent=2) + '\n')
    print(json.dumps({'packagesChecked': len(ordered), 'findings': len(findings), 'incomplete': len(incomplete)}))

if __name__ == '__main__': main()
