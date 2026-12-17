#!/usr/bin/env python3
"""Build classic-script Three.js r149 add-ons from locally pinned ESM sources."""
import os, re, sys
ROOT=os.path.dirname(os.path.abspath(__file__))

def imports_from_three(source):
    match=re.search(r"import\s*\{([^}]*)\}\s*from\s*'three';",source)
    if not match:return [],source
    names=[]
    for item in match.group(1).split(","):
        item=item.strip()
        if item:
            parts=[p.strip() for p in item.split(" as ")]
            names.append((parts[0],parts[-1]))
    return names,source[:match.start()]+source[match.end():]

def remove_imports(source):
    source=re.sub(r"import\s*\{[^}]*\}\s*from\s*'\.{1,2}/[^']*';","",source)
    return re.sub(r"import\s+[A-Za-z_$][\w$]*\s+from\s*'[^']*';","",source)

def exports(source):
    found=[]
    for match in re.finditer(r"export\s*\{([^}]*)\};",source):
        for item in match.group(1).split(","):
            item=item.strip()
            if item:
                parts=[p.strip() for p in item.split(" as ")]
                found.append((parts[0],parts[-1]))
    return found

def convert(source_name,output_name,helpers=()):
    with open(os.path.join(ROOT,source_name),encoding="utf-8") as f: source=f.read()
    names,source=imports_from_three(source)
    source=remove_imports(source)
    public=exports(source)
    body=re.sub(r"export\s*\{[^}]*\};","",source)
    helper_parts=[]; helper_names=[]; helper_public=[]
    for helper_name in helpers:
        with open(os.path.join(ROOT,helper_name),encoding="utf-8") as f: helper=f.read()
        n,helper=imports_from_three(helper)
        helper_names.extend(n); helper_public.extend(exports(helper))
        helper=remove_imports(helper)
        helper=re.sub(r"export\s*\{[^}]*\};","",helper)
        helper=re.sub(r"^export\s+(function|const|let|var|class)\s",r"\1 ",helper,flags=re.M)
        helper_parts.append("\n/* Inlined helper: %s */\n%s\n"%(helper_name,helper))
    bindings=[]; seen=set()
    for original,local in names+helper_names:
        if local not in seen:
            bindings.append(original if original==local else original+": "+local); seen.add(local)
    attach=[]
    helper_aliases=[]
    for original,alias in helper_public:
        if original != alias:
            helper_aliases.append("const %s = %s;"%(alias,original))
    for original,alias in helper_public+public:
        line="THREE.%s = %s;"%(alias,original)
        if line not in attach: attach.append(line)
    wrapper=("/* Generated from %s by build-umd.py. Three.js Authors, MIT. */\n"
      "(function(THREE){'use strict';\n"
      "if(!THREE){console.error('THREE global missing');return;}\n"
      "%s\nconst {%s}=THREE;\n%s\n%s\n%s\n"
      "})(typeof THREE!=='undefined'?THREE:null);\n")%(
        source_name,"".join(helper_parts),", ".join(bindings),"\n".join(helper_aliases),body,"\n".join(attach))
    with open(os.path.join(ROOT,output_name),"w",encoding="utf-8") as f:f.write(wrapper)
    print("built %s (%d bytes)"%(output_name,len(wrapper)))

def main():
    convert("OrbitControls.js","three.umd.OrbitControls.js")
    convert("loaders/DRACOLoader.js","three.umd.DRACOLoader.js")
    convert("loaders/KTX2Loader.js","three.umd.KTX2Loader.js",("utils/WorkerPool.js","libs/ktx-parse.module.js","libs/zstddec.module.js"))
    convert("libs/meshopt_decoder.module.js","three.umd.MeshoptDecoder.js")
    for name in ("GLTFLoader","OBJLoader","STLLoader","PLYLoader","TDSLoader"):
        helper=("utils/BufferGeometryUtils.js",) if name=="GLTFLoader" else ()
        convert("loaders/"+name+".js","three.umd."+name+".js",helper)
    convert("loaders/LWOLoader.js","three.umd.LWOLoader.js",("loaders/lwo/IFFParser.js",))

if __name__=="__main__":sys.exit(main())
