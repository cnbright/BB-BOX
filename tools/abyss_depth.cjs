/**
 * BB-BOX  ·  depth field for the 1672 × 941 abyss artwork.
 *
 * Run with node tools/abyss_depth.cjs. No packages or network needed.
 * Coordinates describe the surfaces in the original, unscaled artwork.
 * This generates scalar disparity weights only. It never writes the artwork.
 * 0 = far plane, 255 = closest plane. Not a metric depth estimate.
 */
const fs = require('node:fs');
const path = require('node:path');
const { deflateSync } = require('node:zlib');
const res = path.resolve(__dirname, '../app/src/main/res/drawable-nodpi');
const W = 1672, H = 941;
const artwork = fs.readFileSync(path.join(res, 'abyss.png'));
if (artwork.readUInt32BE(16) !== W || artwork.readUInt32BE(20) !== H) {
    throw new Error('Depth landmarks require the original 1672 × 941 abyss.png');
}

const field = new Float32Array(W * H);
const gaussian = x => Math.exp(-x * x);
const lerp = (a, b, t) => a + (b - a) * t;

// Soft planes in the water. The shafts spread from the bright patch overhead.
// Keep the left margin and the lower corners quiet, far behind the controls.
for (let y = 0; y < H; y++) {
    const surface = gaussian(y / 73);
    const fade = gaussian(y / 610);
    for (let x = 0; x < W; x++) {
        const dx = x - 1200;
        const water = 19 * gaussian(dx / 800) * gaussian((y - 320) / 455);
        const cap = surface * (20 + 30 * gaussian(dx / 515));
        const light = fade * (11 * gaussian((dx + 1.12*y + 190) / (55 + y*.19))
            + 18 * gaussian((dx + .32*y + 92) / (41 + y*.09))
            + 23 * gaussian((dx + .11*y - 7) / (36 + y*.09))
            + 10 * gaussian((dx - .20*y - 107) / (24 + y*.13))
            + 15 * gaussian((dx - .63*y - 119) / (54 + y*.11)));
        field[y * W + x] = water + cap + light;
    }
}

// An elliptical cross section between each pair of landmarks. Each row is
// [axis position, first edge, second edge, peak weight, relief from rim to peak].
// A frontmost-surface test preserves occlusion at the shoulder and tail.
function volume(rows, vertical = false) {
    for (let i = 1; i < rows.length; i++) {
        const a = rows[i-1], b = rows[i];
        for (let u = a[0]; u <= b[0]; u++) {
            const t = (u - a[0]) / (b[0] - a[0]);
            const lo = lerp(a[1], b[1], t), hi = lerp(a[2], b[2], t);
            const peak = lerp(a[3], b[3], t), relief = lerp(a[4], b[4], t);
            const mid = (lo + hi) / 2, r = Math.max((hi - lo) / 2, 0.5);
            for (let v = Math.ceil(lo); v <= hi; v++) {
                const at = vertical ? u*W + v : v*W + u;
                const arc = Math.sqrt(Math.max(0, 1 - ((v - mid) / r) ** 2));
                field[at] = Math.max(field[at], peak - relief * (1 - arc));
            }
        }
    }
}

// Far fluke, dorsal ridge and receding pectoral.
volume([
    [1437,110,117,66,2], [1447,101,114,70,4], [1461,96,120,73,5],
    [1482,88,133,78,6], [1498,86,141,81,6], [1513,87,126,84,6],
    [1523,100,111,88,3]
]);
volume([
    [1216,157,160,132,4], [1247,148,169,134,7], [1276,136,164,131,6],
    [1286,137,165,129,6], [1289,149,160,128,3], [1307,154,157,126,1]
]);
volume([
    [859,622,633,108,3], [861,605,640,112,5], [870,578,655,115,7],
    [878,555,658,116,9], [886,548,645,117,10], [903,517,614,121,12],
    [914,513,605,122,12], [931,491,576,124,13], [944,485,565,126,13],
    [965,461,545,128,14], [989,453,516,131,13], [1011,449,492,133,12],
    [1030,438,465,136,9], [1051,434,441,135,6]
]);

// Rostrum, rounded body, tapered peduncle and the nearer fluke.
volume([
    [683,495,505,206,3], [687,478,511,211,7], [696,458,517,216,10],
    [712,436,525,223,15], [731,412,517,226,18], [748,401,508,227,21],
    [769,377,501,228,23], [784,371,497,228,25], [810,343,490,229,27],
    [841,329,483,229,30], [881,298,473,228,33], [928,276,469,224,36],
    [962,256,464,220,38], [1004,231,455,215,40], [1047,211,445,210,41],
    [1102,191,432,203,41], [1147,175,417,197,40], [1195,163,397,188,38],
    [1233,154,382,179,35], [1273,151,366,169,32], [1312,154,340,158,28],
    [1352,159,309,146,26], [1394,165,280,135,23], [1424,166,261,126,21],
    [1454,165,243,117,18], [1477,160,228,110,15], [1493,149,214,104,12],
    [1503,137,204,101,10], [1517,113,190,97,9], [1526,92,176,94,8],
    [1536,82,161,92,7], [1548,74,142,91,6], [1568,65,128,90,6],
    [1594,57,108,88,5], [1612,53,91,86,5], [1626,50,72,84,4],
    [1642,52,63,82,3], [1654,57,59,80,1]
]);

// Pectoral projecting toward the viewer. Blend into the barrel at its base.
volume([
    [1089,301,305,203,2], [1104,292,321,205,4], [1128,287,334,209,7],
    [1150,289,344,211,8], [1166,292,348,213,9], [1193,302,365,217,11],
    [1206,309,370,219,11], [1218,314,385,220,12], [1227,318,403,222,12],
    [1242,323,407,224,13], [1276,337,416,227,14], [1292,345,427,229,15],
    [1302,351,447,231,15], [1323,361,451,234,16], [1348,376,463,237,16],
    [1360,386,475,238,16], [1381,399,485,240,15], [1395,410,493,241,15],
    [1425,432,507,243,14], [1454,458,519,244,13], [1473,473,527,245,12],
    [1502,492,535,246,10], [1531,510,540,245,8], [1549,520,540,243,6],
    [1561,530,537,241,3]
]);

// Small shoal between the diver and the light shafts.
for (const [x,y,r,z] of [
    [1226,587,5,84], [1243,592,6,84], [1257,583,5,82], [1267,597,8,94],
    [1288,604,6,92], [1295,569,8,94], [1307,584,12,105], [1320,575,13,100],
    [1327,599,10,97], [1337,585,11,102], [1344,557,8,97], [1350,576,12,98],
    [1356,549,11,95], [1365,562,10,91], [1386,559,10,89], [1396,542,5,83]
]) {
    volume([[x-r,y+3,y+3,z,4],[x,y-2,y+2,z,8],[x+r,y-3,y-3,z,4]]);
}

// The diver and the gaps between the fins move together. Extend this narrow
// subject into the low-detail water so small mask errors never split an arm.
for (let y=600; y<724; y++) {
    const x0 = 1137 + (y-628)*.38;
    for (let x=1086; x<1220; x++) {
        const d = Math.hypot(Math.max(0,Math.abs(x-x0)-17),Math.max(0,628-y,y-697));
        const t = Math.min(1, Math.max(0,(d-2)/24));
        const k = t*t*(3-2*t);
        const p = y*W+x;
        field[p] = lerp(253, field[p], k);
    }
}

// Give the outline a narrow guard band, then roll off depth in the water.
// This keeps horizontal reprojection monotonic along the whale's silhouette.
const tmp = new Float32Array(field.length);
function filter(src, dest, horizontal, radius, extend) {
    const stride = horizontal ? 1 : W, limit = horizontal ? W : H;
    for (let y=0; y<H; y++) for (let x=0; x<W; x++) {
        const p = y*W+x, i = horizontal ? x : y;
        let value = 0;
        for (let n=-radius; n<=radius; n++) {
            const v = src[p+Math.max(-i, Math.min(limit-1-i, n))*stride];
            value = extend ? Math.max(value,v) : value+v;
        }
        dest[p] = extend ? value : value/(2*radius+1);
    }
}
filter(field,tmp,true,6,true);
filter(tmp,field,false,6,true);
for (let pass=0; pass<3; pass++) {
    filter(field,tmp,true,5,false);
    filter(tmp,field,false,4,false);
}

const raw = Buffer.alloc((W+1)*H);
for (let y=0; y<H; y++) {
    for (let x=0; x<W; x++) {
        const p = W*y+x;
        raw[p+y+1] = Math.round(field[p]);
    }
}

// Write 8-bit single-channel PNG with no display gamma or color conversion.
function chunk(tag, data) {
    const buf = Buffer.alloc(data.length + 12);
    buf.writeUInt32BE(data.length);
    buf.write(tag, 4, 'ascii');
    data.copy(buf, 8);
    let crc = 0xffffffff;
    for (let i = 4; i < buf.length - 4; i++) {
        crc ^= buf[i];
        for (let bit = 0; bit < 8; bit++) crc = (crc >>> 1) ^ ((crc & 1) ? 0xedb88320 : 0);
    }
    buf.writeUInt32BE((~crc) >>> 0, buf.length-4);
    return buf;
}
const header = Buffer.alloc(13);
header.writeUInt32BE(W, 0);
header.writeUInt32BE(H, 4);
header[8] = 8;
fs.writeFileSync(path.join(res, 'abyss_depth.png'), Buffer.concat([
    Buffer.from('89504e470d0a1a0a', 'hex'), chunk('IHDR', header),
    chunk('IDAT', deflateSync(raw, { level: 9 })), chunk('IEND', Buffer.alloc(0))
]));
