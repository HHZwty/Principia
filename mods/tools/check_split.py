"""Verify split NeoForge archives after :mods:build (Python 3.11+, standard library)."""
import json
import re
import tomllib
from pathlib import Path
from zipfile import ZipFile

MODS = Path(__file__).resolve().parents[1]
ROOT = MODS / 'foundation/src/main/resources'
META = 'META-INF/neoforge.mods.toml'
VERSION = tomllib.loads((ROOT / META).read_text(encoding='utf-8'))['mods'][0]['version']
PACKAGES = {
    'foundation': ('principia/Principia.class', 'industry/runtime/SimulationScheduler.class',
                   'industry/foundation/MachineLayout.class', 'industry/runtime/MachineRuntime.class'),
    'mechanics': ('principia/mechanics/Mechanics.class', 'industry/core/Workshop.class'),
    'optics': ('principia/optics/Optics.class', 'industry/optics/OpticalWorld.class'),
}


def require(ok, message):
    if not ok:
        raise ValueError(message)


def verify():
    languages = {}
    assets = set()
    packages = set()
    shared = set()
    for name, expected in PACKAGES.items():
        path = MODS / f'build/libs/principia-{name}-{VERSION}+mc1.21.1.jar'
        with ZipFile(path) as jar:
            entries = set(jar.namelist())
            require(set(expected) <= entries, f'{name}: missing entry point or solver')
            meta = tomllib.loads(jar.read(META).decode())
            mod_id = 'principia' if name == 'foundation' else f'principia_{name}'
            require([m['modId'] for m in meta['mods']] == [mod_id], f'{name}: wrong ID')
            dependencies = {d['modId']: d for d in meta['dependencies'][mod_id]}
            required = {k for k, d in dependencies.items() if d['type'] == 'required'}
            require(required == {'minecraft', 'neoforge'} | ({'principia'} if name != 'foundation' else set()),
                    f'{name}: unexpected dependencies: {required}')
            if name != 'foundation':
                require(dependencies['principia']['versionRange'] == f'[{VERSION}]', 'Wrong Foundation version')
            local = {p.rpartition('/')[0] for p in entries if p.endswith('.class')}
            require(not packages & local and 'checks' not in local, f'{name}: split package or test leak')
            packages.update(local)
            files = {p for p in entries if p.startswith('assets/') and not p.endswith('/')}
            if name == 'foundation':
                shared = files
            for p in files:
                if '/lang/' in p:
                    translations = languages.setdefault(p, {})
                    data = json.loads(jar.read(p))
                    require(not translations.keys() & data.keys(), f'{name}: duplicate translations in {p}')
                    translations.update(data)
                    continue
                require(p not in assets, f'{name}: duplicate resource {p}')
                assets.add(p)
                if not p.endswith('.json'):
                    continue
                model = json.loads(jar.read(p))
                for key, ref in re.findall(r'"([^"]+)"\s*:\s*"principia:([^"]+)"', json.dumps(model)):
                    target = f'models/{ref}.json' if key in ('parent', 'model') else f'textures/{ref}.png'
                    require('assets/principia/' + target in files | shared, f'{name}: {p} needs {target}')
    for p in (ROOT / 'assets').rglob('*'):
        if p.is_file():
            key = p.relative_to(ROOT).as_posix()
            if '/lang/' in key:
                require(languages.get(key) == json.loads(p.read_bytes()), f'Language mismatch: {key}')
            else:
                require(key in assets, f'Missing asset: {key}')
    print(f'PASS {VERSION}: three archives, {len(assets)} resources, {len(languages)} languages')


if __name__ == '__main__':
    verify()
