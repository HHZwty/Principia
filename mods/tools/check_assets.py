"""Run the external modelling workflow against this mod, without editing the workflow."""
from pathlib import Path
import argparse
import sys


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('workflow', type=Path, help='directory containing tools/sprite_assert.py')
    tools = parser.parse_args().workflow.resolve() / 'tools'
    if not all((tools / name).is_file() for name in ('check_model_json.py', 'sprite_assert.py')):
        parser.error(f'Cannot find the workflow checkers in {tools}')
    sys.dont_write_bytecode = True
    sys.path.insert(0, str(tools))
    import check_model_json
    import sprite_assert

    pack = Path(__file__).resolve().parents[1] / 'foundation/src/main/resources'
    assets = pack / 'assets/principia'
    findings = check_model_json.check_pack(pack)
    check_model_json.report(findings)
    failed = any(f.severity == 'ERROR' for f in findings)
    for folder, purpose in [('block', 'block'), ('item', 'icon')]:
        textures = sorted((assets / 'textures' / folder).glob('*.png'))
        if not textures:
            parser.error(f'No {folder} textures found')
        for path in textures:
            result = sprite_assert.main(['--png', str(path), '--purpose', purpose, '--strict'])
            failed |= bool(result)
    return int(failed)


if __name__ == '__main__':
    sys.exit(main())
