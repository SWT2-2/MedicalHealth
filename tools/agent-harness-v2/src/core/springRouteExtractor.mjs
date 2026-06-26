import { listFiles, readProjectFile, splitLines } from "./projectFiles.mjs";

const mappingMethods = {
  GetMapping: "GET",
  PostMapping: "POST",
  PutMapping: "PUT",
  DeleteMapping: "DELETE",
  PatchMapping: "PATCH",
  RequestMapping: "ANY"
};

export function extractSpringRoutes({ files, includeInternal = false } = {}) {
  const targets = files?.length
    ? files
    : listFiles("backend-services", [".java"]).filter((file) => file.endsWith("Controller.java"));
  const routes = [];
  for (const file of targets) {
    if (!includeInternal && /\/Internal[A-Za-z0-9_]*Controller\.java$/.test(file)) continue;
    const source = readProjectFile(file);
    if (!source.exists) continue;
    routes.push(...extractRoutesFromController(source.path, source.text));
  }
  return routes;
}

export function extractRoutesFromController(filePath, text) {
  const lines = splitLines(text);
  let classPaths = [""];
  let pendingAnnotations = [];
  const routes = [];

  for (let index = 0; index < lines.length; index += 1) {
    const raw = lines[index];
    const annotation = readMappingAnnotation(lines, index);
    if (annotation) {
      pendingAnnotations.push({ ...annotation, line: index + 1 });
      index = annotation.endIndex;
      continue;
    }

    if (/\bclass\s+[A-Za-z0-9_]+/.test(raw)) {
      const classAnnotation = [...pendingAnnotations].reverse().find((item) => item.kind === "RequestMapping");
      classPaths = classAnnotation ? extractAnnotationPaths(classAnnotation.text) : [""];
      pendingAnnotations = [];
      continue;
    }

    if (pendingAnnotations.length && /\b(public|private|protected)\b/.test(raw)) {
      const signature = collectSignature(lines, index);
      const methodAnnotation = [...pendingAnnotations].reverse().find((item) => mappingMethods[item.kind]);
      if (methodAnnotation) {
        const methodName = signature.text.match(/\b([A-Za-z0-9_]+)\s*\(/)?.[1] || "";
        const methodPaths = extractAnnotationPaths(methodAnnotation.text);
        const httpMethods = extractHttpMethods(methodAnnotation);
        for (const classPath of classPaths) {
          for (const methodPath of methodPaths) {
            for (const httpMethod of httpMethods) {
              routes.push({
                method: httpMethod,
                path: joinPaths(classPath, methodPath),
                controllerFile: filePath,
                line: methodAnnotation.line,
                handler: methodName,
                annotation: methodAnnotation.kind
              });
            }
          }
        }
      }
      pendingAnnotations = [];
      index = signature.endIndex;
      continue;
    }

    if (raw.trim() && !raw.trim().startsWith("@")) pendingAnnotations = [];
  }

  return routes;
}

function readMappingAnnotation(lines, startIndex) {
  const first = lines[startIndex];
  const match = first.match(/@(RequestMapping|GetMapping|PostMapping|PutMapping|DeleteMapping|PatchMapping)\b/);
  if (!match) return undefined;
  const collected = [first.trim()];
  let balance = count(first, "(") - count(first, ")");
  let endIndex = startIndex;
  while (balance > 0 && endIndex + 1 < lines.length) {
    endIndex += 1;
    collected.push(lines[endIndex].trim());
    balance += count(lines[endIndex], "(") - count(lines[endIndex], ")");
  }
  return { kind: match[1], text: collected.join(" "), endIndex };
}

function collectSignature(lines, startIndex) {
  const collected = [];
  let endIndex = startIndex;
  while (endIndex < lines.length) {
    collected.push(lines[endIndex].trim());
    if (lines[endIndex].includes("{")) break;
    endIndex += 1;
  }
  return { text: collected.join(" "), endIndex };
}

function extractAnnotationPaths(annotationText) {
  const inside = annotationText.match(/\((.*)\)/)?.[1];
  if (!inside) return [""];
  const stringPaths = [...inside.matchAll(/"([^"]*)"/g)].map((match) => match[1]);
  const pathLike = stringPaths.filter((value) => value.startsWith("/") || value === "");
  return pathLike.length ? pathLike : [""];
}

function extractHttpMethods(annotation) {
  if (annotation.kind !== "RequestMapping") return [mappingMethods[annotation.kind]];
  const methods = [...annotation.text.matchAll(/RequestMethod\.([A-Z]+)/g)].map((match) => match[1]);
  return methods.length ? methods : ["ANY"];
}

function joinPaths(prefix, suffix) {
  const joined = `/${[prefix, suffix].filter(Boolean).join("/")}`;
  return joined.replace(/\/+/g, "/").replace(/\/$/, "") || "/";
}

function count(value, char) {
  return [...value].filter((item) => item === char).length;
}
