const blocked = new Set(['__proto__', 'prototype', 'constructor'])
const copyDocument = (value) =>
  value === undefined ? undefined : JSON.parse(JSON.stringify(value))
const identity = (value) => JSON.stringify(value)
const object = (value) =>
  value !== null && typeof value === 'object' && !Array.isArray(value)
const validId = (value) =>
  typeof value === 'string' || typeof value === 'number'

function documentTarget(root, path, missing = false) {
  if (!Array.isArray(path) || path.length > 64)
    throw new Error('Invalid document path')
  let value = root,
    parent,
    key
  for (let i = 0; i < path.length; i++) {
    const part = path[i]
    parent = value
    if (typeof part === 'string') {
      if (blocked.has(part) || !object(parent))
        throw new Error('Invalid document path')
      key = part
    } else {
      if (
        !object(part) ||
        !Array.isArray(parent) ||
        typeof part.idField !== 'string' ||
        blocked.has(part.idField) ||
        !validId(part.id)
      )
        throw new Error('Invalid collection selector')
      const indexes = parent.flatMap((item, index) =>
        item?.[part.idField] === part.id ? [index] : [],
      )
      if (indexes.length > 1) throw new Error('Duplicate collection identity')
      key = indexes.length ? indexes[0] : -1
    }
    const exists = key !== -1 && Object.hasOwn(parent, key)
    if (!exists && (!missing || i !== path.length - 1))
      throw new Error('Document path no longer exists')
    value = exists ? parent[key] : undefined
  }
  return {
    value,
    parent,
    key,
    exists: path.length ? key !== -1 && Object.hasOwn(parent, key) : true,
  }
}

export function applyDocumentPatches(root, patches) {
  if (!Array.isArray(patches) || patches.length > 10000)
    throw new Error('Too many document operations')
  for (const patch of patches) {
    const target = documentTarget(
      root,
      patch.path,
      patch.op === 'set' || patch.op === 'insert',
    )
    if (patch.op === 'set') {
      if (!Object.hasOwn(patch, 'value')) throw new Error('Missing patch value')
      if (!patch.path.length) root = copyDocument(patch.value)
      else if (Array.isArray(target.parent) && target.key === -1)
        throw new Error('Use insert for a new collection entry')
      else target.parent[target.key] = copyDocument(patch.value)
    } else if (patch.op === 'remove') {
      if (!patch.path.length || !target.exists)
        throw new Error('Document path no longer exists')
      if (Array.isArray(target.parent))
        target.parent.splice(Number(target.key), 1)
      else delete target.parent[target.key]
    } else if (patch.op === 'insert') {
      const selector = patch.path.at(-1)
      if (
        !Array.isArray(target.parent) ||
        typeof selector !== 'object' ||
        target.exists ||
        patch.value?.[selector.idField] !== selector.id
      )
        throw new Error('Invalid collection insertion')
      const index = Object.hasOwn(patch, 'beforeId')
        ? target.parent.findIndex(
            (item) => item?.[selector.idField] === patch.beforeId,
          )
        : target.parent.length
      if (index < 0) throw new Error('Insertion anchor no longer exists')
      target.parent.splice(index, 0, copyDocument(patch.value))
    } else if (patch.op === 'order') {
      if (
        !Array.isArray(target.value) ||
        !Array.isArray(patch.value) ||
        typeof patch.idField !== 'string' ||
        !patch.idField ||
        blocked.has(patch.idField)
      )
        throw new Error('Invalid collection order')
      const items = new Map(
        target.value.map((item) => [identity(item?.[patch.idField]), item]),
      )
      if (
        items.size !== target.value.length ||
        patch.value.length !== items.size ||
        new Set(patch.value.map(identity)).size !== items.size ||
        patch.value.some((id) => !items.has(identity(id)))
      )
        throw new Error('Collection membership changed')
      target.value.splice(
        0,
        target.value.length,
        ...patch.value.map((id) => items.get(identity(id))),
      )
    } else throw new Error('Unknown document operation')
  }
  return root
}
