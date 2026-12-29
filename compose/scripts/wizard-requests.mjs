// Include legacy writes in negative assertions. New wizard submissions must use a replayable PUT.
export const createsCharacter=row=>row==='POST /chars'||row.startsWith('PUT /chars/creation/')
export const creationResponse=r=>r.request().method()==='PUT'&&
  /^\/api\/chars\/creation\/[a-f0-9-]{36}$/i.test(new URL(r.url()).pathname)
