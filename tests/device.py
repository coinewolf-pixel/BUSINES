"""Проверка на эмуляторе: управляет страницей через отладку WebView, а телефоном через adb."""
import json, re, subprocess, sys, time, urllib.request
import websocket
P = "com.goldstore.biznes"; bad = []; api = sys.argv[1]; new = int(api) >= 33
def sh(c, t=60): return subprocess.run(["adb", "shell", c], capture_output=True, text=True, timeout=t).stdout
def shot(n):
    print("  ..", n, time.strftime("%X"), flush=True)
    open(f"out/{api}-{n}.png", "wb").write(subprocess.run(["adb", "exec-out", "screencap", "-p"], capture_output=True).stdout)
def ok(n, c, info=""):
    print("OK  " if c else "FAIL", n, "" if c else info, flush=True)
    if not c: bad.append(n); shot("fail-%d" % len(bad))
def launch(): sh(f"am start -W -n {P}/com.biznes.app.MainActivity"); time.sleep(4)
def ev(js):
    for i in range(8):
        try: return ev1(js)
        except (OSError, IndexError, subprocess.CalledProcessError, websocket.WebSocketException):
            if i == 7: raise
            time.sleep(3)
def ev1(js):
    pid = sh(f"pidof {P}").strip()
    subprocess.run(["adb", "forward", "tcp:9222", f"localabstract:webview_devtools_remote_{pid}"], check=True, capture_output=True)
    u = [x for x in json.load(urllib.request.urlopen("http://127.0.0.1:9222/json", timeout=20)) if "index.html" in x["url"]][0]["webSocketDebuggerUrl"]
    w = websocket.create_connection(u, timeout=30, suppress_origin=True)
    w.send(json.dumps({"id": 1, "method": "Runtime.evaluate", "params": {"expression": js, "returnByValue": True, "awaitPromise": True}}))
    while True:
        r = json.loads(w.recv())
        if r.get("id") == 1: break
    w.close()
    if "exceptionDetails" in r["result"]: raise Exception(r["result"]["exceptionDetails"])
    return r["result"]["result"].get("value")
def top(): return "\n".join(l for l in sh("dumpsys activity activities").splitlines() if "ResumedActivity" in l)
def tap(rx, tries=8):
    for _ in range(tries):
        sh("uiautomator dump /sdcard/u.xml"); x = sh("cat /sdcard/u.xml")
        for n in re.findall(r"<node [^>]*>", x):
            t = re.search(r' text="([^"]*)"', n)[1]
            if re.fullmatch(rx, t, re.I) and 'enabled="true"' in n:
                a = list(map(int, re.findall(r"\d+", re.search(r'bounds="([^"]*)"', n)[1])))
                sh(f"input tap {(a[0]+a[2])//2} {(a[1]+a[3])//2}"); time.sleep(2); return True
        time.sleep(1)
    return False
def back(): sh("input keyevent 4"); time.sleep(2)

subprocess.run(["adb", "root"]); time.sleep(5); subprocess.run(["adb", "wait-for-device"])
launch(); shot("start"); print("WebView", ev("navigator.userAgent"))
ok("запуск и мост", ev("!!A && document.querySelectorAll('.nav-btn').length") == 6)
ev(open("tests/fixture.js").read()); time.sleep(1); shot("home")
ev("(function(){var c=state.clients[2];c.due=todayISO();c.name='Тест Сегодня';save();render();})()")
if new:
    ev("ACT.remindOn()"); time.sleep(3); shot("ask"); ok("телефон спросил разрешение", tap("Allow")); time.sleep(1)
else: ev("ACT.remindOn()"); time.sleep(2)
ok("напоминания включены", ev("state.settings.remind") is True)
al = sh("dumpsys alarm"); ok("будильник поставлен", P in al)
sh(f"am broadcast -n {P}/com.biznes.app.Reminders -a com.biznes.app.CHECK"); time.sleep(3)
n = sh("dumpsys notification --noredact"); ok("уведомление пришло", "Пора получить оплату" in n and "Тест Сегодня" in n)
sh("cmd statusbar expand-notifications"); time.sleep(3); shot("notify"); sh("cmd statusbar collapse"); time.sleep(1)
launch()
ev("ACT.backupSave()"); time.sleep(4); shot("save"); ok("сохранение файла", tap("Save")); time.sleep(2)
ok("копия отмечена", bool(ev("localStorage.getItem(BKEY)")))
f = sh("ls /sdcard/Download /sdcard/Documents 2>/dev/null"); ok("файл на телефоне", "Moy-biznes-" in f, f)
ev("(function(){var s=state.settings;state=blank();state.settings=s;save();render()})()")
ev("ACT.backupOpen()"); time.sleep(4); shot("open"); ok("файл выбран", tap(r"Moy-biznes-.*")); time.sleep(2)
ev("document.querySelector('[data-yes]').click()"); time.sleep(1); ok("данные вернулись", ev("state.clients.length") == 3)
ev("ACT.backupShare()"); time.sleep(4); shot("share"); ok("окно отправки", "hooser" in top() or "esolver" in top(), top())
c = subprocess.run(["adb", "shell", "content", "read", "--uri", f"content://{P}.backup/x.txt"], capture_output=True, text=True).stdout
ok("файл для отправки читается", c.startswith('{"settings"'), c[:200]); back(); launch()
ev("ACT.dial('c1')"); time.sleep(4); ok("звонилка", "ial" in top(), top()); shot("dial"); back(); back(); launch()
ev("A.openUrl('https://example.com/')"); time.sleep(2); ok("чужие ссылки закрыты", P in top(), top())
ev("state.settings.cc='374';ACT.whatsapp('c1')"); time.sleep(5); ok("WhatsApp открывает ссылку", P not in top(), top()); shot("wa")
launch(); ev("nav('table');ACT.tab('all');ACT.qtype('debt');document.getElementById('q_name').value='Новый';document.getElementById('q_amt').value='5000';ACT.qadd()"); time.sleep(3); shot("table"); ok("таблица, быстрый долг", ev("remain(state.clients[0])") == 5000); ev("ACT.qtype('exp')"); time.sleep(1); shot("table2")
ev("ACT.tab('work')"); time.sleep(1); shot("grid"); ev("ACT.newRow()"); time.sleep(2); shot("gridnew"); ev("document.getElementById('c_in').value='Мгер';ACT.cellOk()"); time.sleep(1); ok("строка в таблице", ev("state.jobs[0].who") == "Мгер"); back(); ok("назад закрывает ячейку", ev("!sel&&view==='table'")); ev("(dropJob(state.jobs[0]),state.clients.shift(),save(),render())")
ev("A.saveExcel('Moy-biznes-test.xlsx',b64(excelData('1')))"); time.sleep(4); ok("сохранение Excel", tap("Save")); time.sleep(2); subprocess.run(["adb", "pull", "/sdcard/Download/Moy-biznes-test.xlsx", f"out/{api}.xlsx"], capture_output=True)
import os, zipfile; f = f"out/{api}.xlsx"; ok("файл Excel целый", os.path.exists(f) and zipfile.ZipFile(f).testzip() is None, sh("ls /sdcard/Download")); launch()
ev("A.shareExcel('Moy.xlsx',b64(excelData('')))"); time.sleep(4); shot("sharex"); ok("отправка Excel", "hooser" in top() or "esolver" in top(), top()); back(); launch()
ev("runVoice('Гагику два контейнера щебня за тридцать тысяч')"); time.sleep(2); shot("voice"); ok("фраза записана", ev("state.jobs[0].qty") == 2 and ev("remain(state.clients[0])") == 30000)
ev("ACT.voiceUndo()"); time.sleep(1); ok("отмена", ev("state.clients.length") == 4)
ev("ACT.talk()"); time.sleep(4); shot("mic-ask"); ok("спросил микрофон", tap("(While using the app|Allow|Only this time)")); time.sleep(6); shot("mic")
print("  голос:", ev("voiceOn"), repr(ev("sheet.innerText.slice(0,120)")), ev("voiceInfo")); ok("приложение живо", ev("document.querySelectorAll('.nav-btn').length") == 6)
ev("hideSheet()"); time.sleep(1); ok("микрофон выключен", ev("voiceOn") is False)
ev("nav('work')"); time.sleep(1); shot("work"); ev("ACT.voiceSetup()"); time.sleep(4); shot("vset"); print("  язык:", top().strip()[:120], ev("voiceInfo") if P in top() else ""); launch()
sh(f"am force-stop {P}"); launch(); ok("данные после перезапуска", ev("state.clients.length") == 4)
ev("ACT.pinSet();'12341234'.split('').forEach(pinKey)"); time.sleep(1); ok("PIN поставлен", ev("!!getPin()"))
sh(f"am force-stop {P}"); launch(); shot("lock"); ok("вход закрыт", ev("pinMode") == "enter")
ev("pinKey('f')"); time.sleep(2); ok("без блокировки телефона не сбросить", ev("!!getPin()&&document.querySelector('#lock .msg').textContent.length>0"))
sh("locksettings set-pin 1111"); ev("pinKey('f')"); time.sleep(4); shot("cred"); sh("input text 1111"); sh("input keyevent 66"); time.sleep(4)
ok("PIN снят блокировкой телефона", ev("!getPin()&&!pinMode")); sh("locksettings clear --old 1111")
ev("nav('clients')"); ev("clientForm()"); time.sleep(1); ev("document.getElementById('f_note').scrollIntoView()"); shot("form")
back(); ok("назад закрывает окно", ev("scrim.hidden")); back(); ok("назад на главную", ev("view") == "home"); back(); ok("назад выходит", P not in top(), top())
e = sh("logcat -d AndroidRuntime:E *:S"); ok("сбоев нет", P not in e, e[-1500:])
print("ПРОВАЛЫ:", bad); sys.exit(bool(bad))
