'use strict';

const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const os = require('node:os');
const path = require('node:path');
const { spawnSync } = require('node:child_process');
const { convert } = require('./convert-pa.cjs');

function source(moves, options = {}) {
    return { emote: { endTick: 20, moves, ...options } };
}

test('按通道排序、换算支点和弧度，保留循环及肘膝', () => {
    const clip = convert(source([
        { tick: 20, easing: 'EASEINOUTQUAD', torso: { y: -0.5 }, rightArm: { x: -4, bend: -Math.PI / 2 } },
        { tick: 10, leftLeg: { y: 12, bend: Math.PI / 4 }, torso: { y: -0.25 } },
    ], { isLoop: 'true', returnTick: 2 }));
    assert.equal(clip.format_version, 1);
    assert.equal(clip.duration, 20);
    assert.equal(clip.loop_from, 2);
    assert.deepEqual(clip.joints, {
        root: { y: [[0, 0], [10, 4], [20, 8, 'quad_in_out']] },
        right_arm: { x: [[0, 0], [20, 1, 'quad_in_out']] },
        right_forearm: { pitch: [[0, 0], [20, -90, 'quad_in_out']] },
        left_leg: { y: [[0, 0]] },
        left_shin: { pitch: [[0, 0], [10, 45]] },
    });
});

test('衔接时保持起始角度，布尔字符串 false 不开启循环', () => {
    const clip = convert(source([{ tick: 1, easing: 'STEP', head: { yaw: 45 } }],
        { degrees: true, isLoop: 'false' }), true);
    assert.equal(clip.loop_from, undefined);
    assert.deepEqual(clip.joints.head.yaw, [[1, 45, 'step']]);
});

test('拒绝未知轨道、无法表示的插值、冲突时间及越界值', () => {
    const move = { tick: 1, head: { yaw: 1 } };
    for (const extra of [{ turn: 1 }, { easing: 'unknown' }, { wing: { x: 0 } }, { head: { bend: 0 } },
        { head: { yaw: NaN } }, { torso: { x: 3000 } }, { tick: 21 }, { tick: -1 }]) {
        assert.throws(() => convert(source([{ ...move, ...extra }])));
    }
    assert.throws(() => convert(source([move, { ...move, tick: 1.00000001 }])), /重复/);
    assert.throws(() => convert(source([move], { isLoop: true, returnTick: 20 })), /returnTick/);
    const many = Array.from({ length: 8193 }, (_, tick) => ({ ...move, tick }));
    assert.throws(() => convert(source(many, { endTick: 8192 })), /8192/);
});

test('目录递归、UTF-8 BOM、部分失败、禁止覆盖及嵌套输出', t => {
    const dir = fs.mkdtempSync(path.join(os.tmpdir(), 'sccore-clips-'));
    t.after(() => fs.rmSync(dir, { recursive: true, force: true }));
    const run = (...args) => spawnSync(process.execPath, [require.resolve('./convert-pa.cjs'), ...args], { cwd: dir, encoding: 'utf8' });
    const input = path.join(dir, 'in', 'sub', 'test.json');
    const output = path.join(dir, 'out', 'sub', 'test.json');
    fs.mkdirSync(path.dirname(input), { recursive: true });
    const data = source([{ tick: 2, head: { pitch: 10 } }], { degrees: true });
    fs.writeFileSync(input, '\uFEFF' + JSON.stringify(data));
    fs.writeFileSync(path.join(dir, 'in', 'bad.json'), '{}');
    assert.equal(run('in', 'in/out').status, 1);
    assert.equal(run('in', 'out').status, 1);
    assert.deepEqual(JSON.parse(fs.readFileSync(output)), convert(data));
    assert.equal(fs.existsSync(path.join(dir, 'out', 'bad.json')), false);
    assert.match(run(input, output, '--hold-first').stderr, /拒绝覆盖/);
    assert.deepEqual(JSON.parse(fs.readFileSync(output)), convert(data));
    assert.equal(run(input, 'hold.json', '--hold-first').status, 0);
    assert.deepEqual(JSON.parse(fs.readFileSync(path.join(dir, 'hold.json'))), convert(data, true));
});
