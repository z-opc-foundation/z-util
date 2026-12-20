/**
 * 008 前端开发规范守卫（node --test，零依赖，只读）。
 *
 * 盯住 008 里可机械判定的硬规则，任一被改坏即红：
 *   §6  路由唯一所有者：同一 suit 内只能有一处 <BrowserRouter>
 *   §6  依赖声明：带控制台外壳的包必须引 @yuku123/z-frontend-common
 *   §10 菜单项必须配 icon
 *   §7  菜单末项恒为组件文档，且每个菜单 key 都有对应路由
 *   §14 菜单 key 统一以产品名前缀起头
 */
import test from 'node:test'
import assert from 'node:assert/strict'
import fs from 'node:fs'
import path from 'node:path'
import {fileURLToPath} from 'node:url'

const HERE = path.dirname(fileURLToPath(import.meta.url))
const FE = path.resolve(HERE, '..')
const SKIP = new Set(['node_modules', 'dist', 'dist-lib', '.git', 'build', 'coverage'])

function walk(dir, out = []) {
    for (const e of fs.readdirSync(dir, {withFileTypes: true})) {
        if (SKIP.has(e.name) || e.name.startsWith('dist.') || e.name.startsWith('dist.bak')) continue
        const p = path.join(dir, e.name)
        if (e.isDirectory()) walk(p, out)
        else out.push(p)
    }
    return out
}

function stripComments(src) {
    return src.replace(/\/\*[\s\S]*?\*\//g, '').replace(/(^|[^:])\/\/.*$/gm, '$1')
}

/** 模板串里的 ${...} 清成空串，避免花括号/前缀干扰解析 */
function stripTpl(src) {
    return src.replace(/\$\{[^}]*\}/g, '')
}

/** 从 `name = [` 起做方括号配对，取数组体；找不到返回 null */
function arrayBody(code, nameRe) {
    const m = nameRe.exec(code)
    if (!m) return null
    const start = code.indexOf('[', m.index + m[0].length)
    if (start < 0) return null
    let depth = 0
    for (let i = start; i < code.length; i++) {
        if (code[i] === '[') depth++
        else if (code[i] === ']') {
            depth--
            if (depth === 0) return code.slice(start + 1, i)
        }
    }
    return null
}

/** 抓 manifest 里的 menuItems 条目：返回 { key, label, icon } */
function parseMenuItems(code) {
    const src = stripTpl(stripComments(code))
    const body = arrayBody(src, /menuItems\s*(?::[^=]+)?=\s*/)
    if (!body) return []
    return [...body.matchAll(/\{[^{}]*\}/g)]
        .map((x) => x[0])
        .filter((en) => /key\s*:/.test(en) && /label\s*:/.test(en))
        .map((en) => {
            const key = (en.match(/key\s*:\s*['"`]([^'"`]+)['"`]/) || [])[1] || ''
            const label = (en.match(/label\s*:\s*['"`]([^'"`]+)['"`]/) || [])[1] || ''
            return {key: key.trim(), label, icon: /icon\s*:/.test(en)}
        })
}

/** 抓 routes / routeTable 里声明的 path 列表 */
function parseRoutePaths(code) {
    const src = stripTpl(stripComments(code))
    const body = arrayBody(src, /(?:routeTable|routes)\s*(?::[^=]+)?=\s*/)
    if (!body) return []
    return [...body.matchAll(/path\s*:\s*['"`]([^'"`]+)['"`]/g)].map((x) => x[1])
}

/** 菜单 key 是否被某条路由覆盖（静态匹配或通配 /x/* 覆盖） */
function routeCovers(key, paths) {
    if (paths.includes(key)) return true
    return paths.some((p) => p.endsWith('/*') && key.startsWith(p.slice(0, -1)))
}

const ALL = walk(FE)
const MANIFESTS = ALL.filter((f) => /pages-manifest\.(jsx?|tsx?)$/.test(f) && /[/\\]src[/\\]/.test(f))
const SOURCES = ALL.filter((f) => /\.(jsx?|tsx?)$/.test(f) && !/\.(test|spec)\./.test(f))
const rel = (f) => path.relative(FE, f)

test('守卫自检：parseMenuItems 取到 key/label 且识别缺 icon', () => {
    const code = `
      export const menuItems = [
        { key: '/demo/home', label: '首页', icon: <HomeOutlined /> },
        { key: '/demo/list', label: '列表' },
      ]
    `
    const items = parseMenuItems(code)
    assert.equal(items.length, 2)
    assert.deepEqual(items[0], {key: '/demo/home', label: '首页', icon: true})
    assert.deepEqual(items[1], {key: '/demo/list', label: '列表', icon: false})
})

test('守卫自检：stripTpl 后 ${P} 模板 key 能被正常取到', () => {
    const code = `
      const P = import.meta.env.BASE_URL.replace(/\\/$/, '')
      export const menuItems = [
        { key: \`\${P}/z-demo/home\`, label: '首页', icon: <HomeOutlined /> },
      ]
    `
    assert.deepEqual(parseMenuItems(code), [{key: '/z-demo/home', label: '首页', icon: true}])
})

test('守卫自检：routeCovers 认静态路由与通配路由', () => {
    assert.equal(routeCovers('/z-crm/customers', ['/z-crm/home', '/z-crm/*']), true)
    assert.equal(routeCovers('/z-crm/docs', ['/z-crm/home']), false)
    assert.equal(routeCovers('/z-crm/docs', ['/z-crm/docs']), true)
})

test('§6 路由唯一所有者：同一 suit 内不得出现两层 <BrowserRouter>', () => {
    const bySuit = new Map()
    for (const f of SOURCES) {
        const rp = rel(f)
        if (!/(^|[/\\])[^/\\]*-suit[/\\]/.test(rp)) continue
        if (!/<BrowserRouter\b/.test(stripComments(fs.readFileSync(f, 'utf8')))) continue
        const suit = rp.split(path.sep).find((seg) => seg.endsWith('-suit'))
        bySuit.set(suit, (bySuit.get(suit) || []).concat(rp))
    }
    const bad = [...bySuit]
        .filter(([, files]) => files.length > 1)
        .map(([suit, files]) => `${suit} 有 ${files.length} 个文件写 <BrowserRouter>：${files.join(', ')}`)
    assert.deepEqual(bad, [], `路由唯一所有者违规：\n${bad.join('\n')}`)
})

test('§6 带控制台外壳的仓必须引 @yuku123/z-frontend-common', () => {
    const hasShell = MANIFESTS.some((f) => /-suit[/\\]src[/\\]/.test(rel(f)))
    if (!hasShell) return
    let ok = false
    for (const f of ALL.filter((f) => path.basename(f) === 'package.json')) {
        try {
            const pkg = JSON.parse(fs.readFileSync(f, 'utf8'))
            const deps = {...(pkg.dependencies || {}), ...(pkg.devDependencies || {})}
            if (deps['@yuku123/z-frontend-common']) ok = true
        } catch { /* ignore broken json */ }
    }
    assert.ok(ok, '带控制台外壳（*-suit 有 pages-manifest）却没引 @yuku123/z-frontend-common')
})

test('§10 每个 manifest 的菜单项都必须配 icon', () => {
    assert.ok(MANIFESTS.length > 0, '未找到任何 pages-manifest（suit 或组件包 src 下）')
    for (const f of MANIFESTS) {
        const items = parseMenuItems(fs.readFileSync(f, 'utf8'))
        assert.ok(items.length > 0, `${rel(f)} 解析不到任何 menuItems 条目`)
        const missing = items.filter((i) => !i.icon).map((i) => i.label || i.key)
        assert.deepEqual(missing, [], `${rel(f)} 菜单项缺 icon：${missing.join(', ')}`)
    }
})

test('§7/§14 菜单末项是组件文档，prefix 统一，且每个 key 都有路由', () => {
    for (const f of MANIFESTS) {
        const code = fs.readFileSync(f, 'utf8')
        const items = parseMenuItems(code)
        const paths = parseRoutePaths(code)
        const keys = items.map((i) => i.key)
        const prefix = keys.length ? `/${keys[0].split('/').filter(Boolean)[0]}` : ''
        assert.ok(keys.every((k) => k.startsWith(prefix + '/')), `${rel(f)} 菜单 key 未统一以 ${prefix}/ 起头：${keys.join(', ')}`)
        assert.match(keys[keys.length - 1], /\/docs?$/, `${rel(f)} 菜单末项必须是组件文档，实际是 ${keys[keys.length - 1]}`)
        const uncovered = keys.filter((k) => !routeCovers(k, paths))
        assert.deepEqual(uncovered, [], `${rel(f)} 菜单 key 没有对应路由：${uncovered.join(', ')}`)
    }
})
