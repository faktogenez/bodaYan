# -*- coding: utf-8 -*-
"""Генератор ресурсов для плагина IslandGuard.

Читает BentoBox-blueprint (.blu = ZIP с одним JSON) и печатает компактный
текстовый список блоков, который плагин использует для восстановления острова
(IslandGuard: repair / integrity check без зависимости от BentoBox API).

Формат результата (res/blueprints/<name>.csv):
    строка 1 :  #bedrock <x> <y> <z>        -- локальный якорь (позиция bedrock в .blu)
    далее    :  <pass>,<x>,<y>,<z>,<blockData>
                pass = 1 (обычные блоки) или 2 (attached: торч/таблички/двери)

Координаты — локальные (0-based), как в .blu. Мировые вычисляет плагин:
    world = islandCenter - bedrock + local
"""
import io, json, os, sys, zipfile

HERE = os.path.dirname(os.path.abspath(__file__))
RES = os.path.normpath(os.path.join(HERE, '..', 'res', 'blueprints'))
BLU_DIR = r'C:\Server_Skyblock\plugins\BentoBox\addons\BSkyBlock\blueprints'

# blueprint id -> .blu file
JOBS = ['is_modern']


def load_blu(path):
    with zipfile.ZipFile(path) as z:
        name = z.namelist()[0]
        return json.loads(z.read(name).decode('utf-8'))


def emit(bp_id):
    src = os.path.join(BLU_DIR, bp_id + '.blu')
    doc = load_blu(src)
    bedrock = doc['bedrock']
    out = io.StringIO()
    out.write('#bedrock %d %d %d\n' % (int(bedrock[0]), int(bedrock[1]), int(bedrock[2])))
    n = 0
    for entry in doc.get('blocks', []):
        pos, blk = entry[0], entry[1]
        out.write('1,%d,%d,%d,%s\n' % (int(pos[0]), int(pos[1]), int(pos[2]), blk['blockData']))
        n += 1
    for entry in doc.get('attached', []):
        pos, blk = entry[0], entry[1]
        out.write('2,%d,%d,%d,%s\n' % (int(pos[0]), int(pos[1]), int(pos[2]), blk['blockData']))
        n += 1
    os.makedirs(RES, exist_ok=True)
    dst = os.path.join(RES, bp_id + '.csv')
    with open(dst, 'w', encoding='utf-8', newline='\n') as f:
        f.write(out.getvalue())
    print('%-12s blocks=%d bedrock=%s -> %s (%dB)'
          % (bp_id, n, bedrock, dst, os.path.getsize(dst)))


if __name__ == '__main__':
    for j in (sys.argv[1:] or JOBS):
        emit(j)
    print('DONE')
