#!/usr/bin/env node
'use strict';

const fs = require('node:fs');
const path = require('node:path');

const usage = `用法：node tools/convert-pa.cjs <输入.json> <输出.json> [--hold-first]
      node tools/convert-pa.cjs <输入目录> <输出目录> [--hold-first]
递归转换 Player Animator 的 emote.moves，保留相对路径，不覆盖已有文件。
--hold-first  首个关键帧之前保持起始姿态，而不是从零姿态过渡。`;

// 除全身位移外，旧轨道保存的是支点坐标，SCCore 保存的是局部偏移。
const parts = new Map([
    ['torso',    { joint: 'root',      bend: 'chest' }],
    ['body',     { joint: 'waist',     bend: 'chest',         pivot: [0, 0, 0] }],
    ['head',     { joint: 'head',                             pivot: [0, 0, 0] }],
    ['rightArm', { joint: 'right_arm', bend: 'right_forearm', pivot: [-5, 2, 0] }],
    ['leftArm',  { joint: 'left_arm',  bend: 'left_forearm',  pivot: [5, 2, 0] }],
    ['rightLeg', { joint: 'right_leg', bend: 'right_shin',    pivot: [-1.9, 12, 0] }],
    ['leftLeg',  { joint: 'left_leg',  bend: 'left_shin',     pivot: [1.9, 12, 0] }],
]);
const easingNames = new Map([
    ['LINEAR', 'linear'], ['STEP', 'step'], ['CONSTANT', 'step'],
    ['EASEINOUTQUAD', 'quad_in_out'], ['QUADINOUT', 'quad_in_out'],
]);

function check(ok, message) {
    if (!ok) throw new Error(message);
}

function flag(value, field) {
    if (value === undefined || value === false || value === 'false') return false;
    if (value === true || value === 'true') return true;
    throw new Error(`${field} 必须是 true 或 false`);
}

function addPart(joints, name, channels, { at, tick, ease, degrees }) {
    const part = parts.get(name);
    check(part, `${at} 不支持部位 ${name}`);
    check(channels && typeof channels === 'object' && !Array.isArray(channels), `${at}.${name} 必须是对象`);
    for (const [key, value] of Object.entries(channels)) {
        const field = `${at}.${name}.${key}`;
        check(Number.isFinite(value), `${field} 必须是有限数值`);
        if (key === 'axis' && value === 0) continue;
        const joint = key === 'bend' ? part.bend : part.joint;
        const channel = key === 'bend' ? 'pitch' : key;
        const axis = ['x', 'y', 'z'].indexOf(channel);
        check(joint && (axis >= 0 || ['pitch', 'yaw', 'roll'].includes(channel)), `不支持通道 ${field}`);
        let amount;
        if (axis < 0) amount = degrees ? value : value * 180 / Math.PI;
        else if (joint === 'root') amount = value * [16, -16, 16][axis];
        else amount = value - part.pivot[axis];
        check(Math.abs(amount) <= 36000, `${field} 转换后超过 SCCore 的数值上限`);
        const frame = [tick, Number(amount.toFixed(6))];
        if (ease !== 'linear') frame.push(ease);
        const tracks = joints[joint] ??= {};
        (tracks[channel] ??= []).push(frame);
    }
}

function convert(input, holdFirst = false) {
    const emote = input?.emote;
    check(Array.isArray(emote?.moves) && emote.moves.length, '需要含 emote.moves 的 PA 动画 JSON');
    const duration = emote.endTick;
    check(Number.isInteger(duration) && duration >= 1 && duration <= 72000, 'endTick 必须是 1–72000 的整数');
    const degrees = flag(emote.degrees, 'degrees');
    const clip = { format_version: 1 };
    for (const field of ['author', 'description']) {
        if (typeof input[field] === 'string') clip[field] = input[field];
    }
    clip.duration = duration;
    if (flag(emote.isLoop, 'isLoop')) {
        const loop = emote.returnTick ?? 0;
        check(Number.isInteger(loop) && loop >= 0 && loop < duration, '循环起点 returnTick 必须在 [0, endTick) 内');
        clip.loop_from = loop;
    }
    const joints = {};
    for (const [index, move] of emote.moves.entries()) {
        const at = `moves[${index}]`;
        const { tick, turn = 0, easing = 'LINEAR', ...blocks } = move ?? {};
        check(Number.isFinite(tick) && tick >= 0 && tick <= duration, `${at} 的 tick 超出动画范围`);
        check(turn === 0, `${at} 不支持非零 turn，请先烘焙多圈旋转`);
        const ease = typeof easing === 'string' && easingNames.get(easing.toUpperCase().replaceAll('_', ''));
        check(ease, `${at} 不支持缓动 ${easing}`);
        check(Object.keys(blocks).length, `${at} 没有关节数据`);
        for (const [name, channels] of Object.entries(blocks)) {
            addPart(joints, name, channels, { at, tick, ease, degrees });
        }
    }
    let count = 0;
    for (const [joint, tracks] of Object.entries(joints)) {
        for (const [channel, frames] of Object.entries(tracks)) {
            frames.sort((a, b) => a[0] - b[0]);
            if (frames[0][0] > 0 && (!holdFirst || frames[0][1] === 0)) frames.unshift([0, 0]);
            // Java 端以 float 存时间，相邻 tick 在缩窄后也必须不同。
            for (let i = 1; i < frames.length; i++) {
                check(Math.fround(frames[i][0]) > Math.fround(frames[i - 1][0]), `${joint}.${channel} 在 tick ${frames[i][0]} 重复`);
            }
            if (frames.every(frame => frame[1] === 0)) tracks[channel] = [[0, 0]];
            count += tracks[channel].length;
        }
    }
    check(count > 0 && count <= 8192, `转换后关键帧数 ${count} 不在 1–8192 范围内`);
    return { ...clip, joints };
}

// 与内置素材一致，每条轨道占一行。
function format(value, indent = '') {
    if (typeof value !== 'object' || Array.isArray(value)) return JSON.stringify(value);
    const next = indent + '  ';
    const fields = Object.entries(value).map(([key, child]) => `${next}${JSON.stringify(key)}: ${format(child, next)}`);
    return `{\n${fields.join(',\n')}\n${indent}}`;
}

function convertFile(source, target, holdFirst) {
    const text = new TextDecoder('utf-8', { fatal: true }).decode(fs.readFileSync(source));
    const input = JSON.parse(text);
    const clip = convert(input, holdFirst);
    const json = format(clip) + '\n';
    check(Buffer.byteLength(json) <= 512 * 1024, '转换后 JSON 超过 512 KiB');
    const { beginTick = 0, stopTick } = input.emote;
    if (beginTick !== 0 || (stopTick !== undefined && stopTick !== 2147483647)) {
        console.warn(`${source}：保留原始 tick；beginTick、stopTick 的播放控制请在调用端设置。`);
    }
    fs.mkdirSync(path.dirname(target), { recursive: true });
    fs.writeFileSync(target, json, { flag: 'wx' });
    console.log(`${source} → ${target}`);
}

function* files(dir) {
    for (const item of fs.readdirSync(dir, { withFileTypes: true })) {
        const file = path.join(dir, item.name);
        if (item.isDirectory()) yield* files(file);
        else if (item.isFile() && item.name.endsWith('.json')) yield file;
    }
}

function main(args) {
    if (args.includes('--help') || args.includes('-h')) return console.log(usage);
    const hold = args.includes('--hold-first');
    const paths = args.filter(arg => arg !== '--hold-first');
    check(paths.length === 2 && !paths.some(arg => arg.startsWith('--')), usage);
    const [source, target] = paths.map(file => path.resolve(file));
    const batch = fs.statSync(source).isDirectory();
    if (batch) {
        const rel = path.relative(source, target);
        check(path.isAbsolute(rel) || rel === '..' || rel.startsWith('..' + path.sep), '输出目录不能在输入目录内');
    } else {
        check(target.endsWith('.json'), '单文件模式请指定输出 .json 文件名');
    }
    const inputs = batch ? [...files(source)] : [source];
    check(inputs.length, '输入目录中没有 .json 文件');
    let failed = 0;
    for (const file of inputs) {
        const output = batch ? path.join(target, path.relative(source, file)) : target;
        try {
            convertFile(file, output, hold);
        } catch (error) {
            failed++;
            console.error(`${file}：${error.code === 'EEXIST' ? `拒绝覆盖 ${output}` : error.message}`);
        }
    }
    console.log(`成功 ${inputs.length - failed}，失败 ${failed}`);
    if (failed) process.exitCode = 1;
}

if (require.main === module) {
    try {
        main(process.argv.slice(2));
    } catch (error) {
        console.error(error.message);
        process.exitCode = 1;
    }
}

module.exports = { convert };
