#!/usr/bin/env python3
"""Russian evidence summary; missing/skipped checks are never converted to success."""
import argparse, os, pathlib, re, sys, xml.etree.ElementTree as ET
LABEL={"success":"✅ пройдено","failure":"❌ ошибка","skipped":"⏭ пропущено","cancelled":"⏹ отменено"}
def read(path):
 p=pathlib.Path(path);return p.read_text(errors="replace") if p.is_file() else ""
def outcome(s):return LABEL.get(s,"❔ нет подтверждения")
def count(text,pattern):
 m=re.search(pattern,text);return int(m.group(1)) if m else None
def row(name,value):return f"| {name} | {value} |"
def evidence(v):return str(v) if v is not None else "нет подтверждения"
def report(args):
 privacy=read(args.privacy_log); tests=read(args.tests_log); build=read(args.build_log)
 checks=[("Политика обновления",count(tests,r"PASS (\d+) policy cases")),("Охрана паузы/сеансов",count(tests,r"PASS (\d+) independent idle gate cases")),("Base64 Android API23",count(tests,r"PASS (\d+) Base64 API23 compatibility cases")),("Политика тихих уведомлений",count(tests,r"PASS (\d+) notice policy cases")),("Локальные HTTPS проверки уведомлений",count(tests,r"PASS (\d+) actual HTTPS feed assertions including metadata screen/call cancellation"))]
 scan=count(privacy,r"privacy gate: (\d+) finding\(s\)");selftest=count(privacy,r"PASS (\d+) privacy scan fixtures")
 js=[("Навигация каталога","PASS all69 drawer local arrows" in tests),("Раскладка камер","PASS all1..4 tiles" in tests),("Учебный домофон","PASS: mute/hide preserve call" in tests)]
 errors=warnings=None; findings=[]
 p=pathlib.Path(args.lint_xml)
 if p.is_file():
  try:
   issues=ET.parse(p).getroot().findall("issue")
   errors=sum(i.get("severity") in ("Error","Fatal") for i in issues);warnings=sum(i.get("severity")=="Warning" for i in issues)
   for i in issues:
    if i.get("severity") not in ("Error","Fatal"):continue
    loc=i.find("location"); f=loc.get("file","") if loc is not None else ""; f=f.split("/app/",1)[-1] if "/app/" in f else pathlib.PurePath(f).name
    findings.append((i.get("id","lint"),f,loc.get("line","?") if loc is not None else "?"))
  except (ET.ParseError,OSError):pass
 assembled=bool(args.apk and pathlib.Path(args.apk).is_file()); successful="BUILD SUCCESSFUL" in build
 valid=args.privacy=="success" and scan==0 and selftest is not None and selftest>=10 and args.tests=="success" and all(v is not None and v>=minimum for (_,v),minimum in zip(checks,(30,17,527,49,26))) and all(v for _,v in js) and "PASS Android notice SDK compile and icon resource" in tests and args.build=="success" and successful and errors==0 and assembled
 repo=os.getenv("GITHUB_REPOSITORY","Gakuzi/akvilon-tv");sha=os.getenv("GITHUB_SHA","");run=os.getenv("GITHUB_RUN_ID","")
 lines=["# Проверка перед слиянием","",("**✅ Автоматические проверки прошли.**" if valid else "**❌ Проверки не завершены успешно. Слияние не готово.**"),""]
 if sha:lines.append(f"- [Точный проверенный коммит](https://github.com/{repo}/commit/{sha})")
 if run:lines.append(f"- [Полный журнал GitHub Actions](https://github.com/{repo}/actions/runs/{run})")
 if sha:lines.append(f"- [Что изменено, добавлено и исправлено](https://github.com/{repo}/blob/{sha}/RELEASE_NOTES_RU.md)")
 lines+=["","| Проверка | Фактический результат |","|---|---|",row("Статический скан секретов и приватных маркеров",outcome(args.privacy)+f"; находок: {evidence(scan)}, самотесты: {evidence(selftest)}"),row("Модельные и UI-тесты",outcome(args.tests))]
 for n,v in checks:lines.append(row(n,evidence(v)+" успешных проверок" if v is not None else "не подтверждено"))
 for n,v in js:lines.append(row(n,"PASS (синтетика)" if v else "не подтверждено"))
 lines += [row("Gradle / сборка",outcome(args.build)+("; BUILD SUCCESSFUL" if successful else "")),row("Android lint",f"ошибок: {evidence(errors)}, предупреждений: {evidence(warnings)}"),row("Неподписанный APK","собран в CI, не опубликован" if assembled and args.build=="success" else "не подтверждено"),""]
 if findings:
  lines.append("### Ошибки lint (без содержимого файлов)")
  for issue,f,line in findings[:20]:lines.append(f"- {issue}: {f}:{line}")
 lines+=["### Что ещё требует проверки","- Реальный Android TV: установка/отмена, разрешения, пульт, прерывание вызовом.","- Закрытый канал тестеров, настоящий домофон, звук/дверь и подпись будущего релиза не подтверждаются этими тестами.","- Автоскан эвристический: вручную проверяются персональные данные, закрытые идентификаторы, сторонние ресурсы и лицензии. Нулевые находки не заменяют ревью.","- Откат: не сливать PR и не публиковать APK; сохранить предыдущую проверенную версию.","- Гоша готовит PR и отчёт; владелец один решает merge/release.",""]
 return "\n".join(lines),valid
def main():
 p=argparse.ArgumentParser()
 for k in ("privacy","tests","build","privacy-log","tests-log","build-log","lint-xml","apk"):p.add_argument("--"+k,required=True)
 a=p.parse_args();md,valid=report(a)
 summary=os.getenv("GITHUB_STEP_SUMMARY")
 if summary:
  with open(summary,"a",encoding="utf-8") as f:f.write(md+"\n")
 else:print(md)
 return 0 if valid else 1
if __name__=="__main__":sys.exit(main())
