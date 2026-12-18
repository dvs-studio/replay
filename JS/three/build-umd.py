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
                pair=(parts[0],parts[-1])
                if pair not in found: found.append(pair)
    # WorkerPool and several helper modules use direct named declarations.
    for match in re.finditer(r"^export\s+(?:async\s+)?(?:function|const|let|var|class)\s+([A-Za-z_$][\w$]*)",source,flags=re.M):
        pair=(match.group(1),match.group(1))
        if pair not in found: found.append(pair)
    return found

def convert(source_name,output_name,helpers=()):
    with open(os.path.join(ROOT,source_name),encoding="utf-8") as f: source=f.read()
    names,source=imports_from_three(source)
    source=remove_imports(source)
    public=exports(source)
    body=re.sub(r"export\s*\{[^}]*\};","",source)
    helper_modules=[]
    for index,helper_name in enumerate(helpers):
        with open(os.path.join(ROOT,helper_name),encoding="utf-8") as f: helper=f.read()
        helper_names,helper=imports_from_three(helper)
        helper_public=exports(helper)
        helper=remove_imports(helper)
        helper=re.sub(r"export\s*\{[^}]*\};","",helper)
        helper=re.sub(r"^export\s+(function|const|let|var|class)\s",r"\1 ",helper,flags=re.M)
        helper_bindings=[]; seen_helper=set()
        for original,local in helper_names:
            if local not in seen_helper:
                helper_bindings.append(original if original==local else original+": "+local)
                seen_helper.add(local)
        return_items=[]
        for original,alias in helper_public:
            key=alias if re.match(r"^[A-Za-z_$][\w$]*$",alias) else repr(alias)
            return_items.append("%s: %s"%(key,original))
        module_name="__replayHelper%d"%index
        module_source=("(function(THREE){'use strict';\n"
          "const {%s}=THREE;\n%s\nreturn {%s};\n})(THREE)")%(
            ", ".join(helper_bindings),helper,", ".join(return_items))
        helper_modules.append((module_name,module_source,helper_public))
    bindings=[]; seen=set()
    for original,local in names:
        if local not in seen:
            bindings.append(original if original==local else original+": "+local)
            seen.add(local)
    helper_bindings=[]
    helper_attach=[]
    for module_name,_,helper_public in helper_modules:
        for original,alias in helper_public:
            if re.match(r"^[A-Za-z_$][\w$]*$",alias):
                if alias not in seen:
                    helper_bindings.append("const %s = %s.%s;"%(alias,module_name,alias))
                    seen.add(alias)
                line="THREE.%s = %s.%s;"%(alias,module_name,alias)
            else:
                line="THREE[%r] = %s[%r];"%(alias,module_name,alias)
            if line not in helper_attach: helper_attach.append(line)
    public_attach=[]
    for original,alias in public:
        line="THREE.%s = %s;"%(alias,original)
        if line not in public_attach: public_attach.append(line)
    helper_code="\n".join("const %s = %s;"%(name,module) for name,module,_ in helper_modules)
    wrapper=("/* Generated from %s by build-umd.py. Three.js Authors, MIT. */\n"
      "(function(THREE){'use strict';\n"
      "if(!THREE){console.error('THREE global missing');return;}\n"
      "%s\nconst {%s}=THREE;\n%s\n%s\n%s\n"
      "})(typeof THREE!=='undefined'?THREE:null);\n")%(
        source_name,helper_code,", ".join(bindings),"\n".join(helper_bindings),
        body,"\n".join(helper_attach+public_attach))
    with open(os.path.join(ROOT,output_name),"w",encoding="utf-8") as f:f.write(wrapper)
    print("built %s (%d bytes)"%(output_name,len(wrapper)))

def main():
    convert("OrbitControls.js","three.umd.OrbitControls.js")
    convert("loaders/DRACOLoader.js","three.umd.DRACOLoader.js")
    convert("loaders/MTLLoader.js","three.umd.MTLLoader.js")
    convert("loaders/KTX2Loader.js","three.umd.KTX2Loader.js",("utils/WorkerPool.js","libs/ktx-parse.module.js","libs/zstddec.module.js"))
    convert("libs/meshopt_decoder.module.js","three.umd.MeshoptDecoder.js")
    for name in ("GLTFLoader","OBJLoader","STLLoader","PLYLoader","TDSLoader"):
        helper=("utils/BufferGeometryUtils.js",) if name=="GLTFLoader" else ()
        convert("loaders/"+name+".js","three.umd."+name+".js",helper)
    convert("loaders/LWOLoader.js","three.umd.LWOLoader.js",("loaders/lwo/IFFParser.js",))

if __name__=="__main__":sys.exit(main())
