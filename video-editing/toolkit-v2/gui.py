import json,sys,subprocess
from pathlib import Path
from PySide6.QtWidgets import QApplication,QWidget,QVBoxLayout,QPushButton,QPlainTextEdit,QFileDialog,QMessageBox,QLabel
from PySide6.QtCore import QProcess

def launch():
    app=QApplication(sys.argv[:1]); window=QWidget(); window.setWindowTitle('Video Editor V2.0'); layout=QVBoxLayout(window)
    editor=QPlainTextEdit(); log=QPlainTextEdit(); log.setReadOnly(True); layout.addWidget(QLabel('独立音视频时间轴 JSON（人工确认后渲染）')); layout.addWidget(editor)
    process=QProcess(window); process.setProcessChannelMode(QProcess.MergedChannels)
    process.readyReadStandardOutput.connect(lambda:log.appendPlainText(bytes(process.readAllStandardOutput()).decode(errors='replace')))
    def load():
        f,_=QFileDialog.getOpenFileName(window,'打开工程','','JSON (*.json)')
        if f: editor.setPlainText(Path(f).read_text())
    def add(kind):
        f,_=QFileDialog.getOpenFileName(window,'选择素材')
        if not f:return
        try:
            plan=json.loads(editor.toPlainText() or '{}'); plan.setdefault(kind,[]).append({'file':f,'speed':1}); plan['confirmed']=False; editor.setPlainText(json.dumps(plan,ensure_ascii=False,indent=2))
        except Exception as e: QMessageBox.warning(window,'错误',str(e))
    def preview():
        f,_=QFileDialog.getOpenFileName(window,"0.25x 预览")
        if f: subprocess.Popen([sys.executable,str(Path(__file__).with_name("main.py")),"preview",f])
    def export():
        if process.state()!=QProcess.NotRunning:return
        try:
            plan=json.loads(editor.toPlainText());
            if QMessageBox.question(window,'确认','已人工核对所有剪辑点及轨道？')!=QMessageBox.Yes:return
            plan['confirmed']=True; f,_=QFileDialog.getSaveFileName(window,'保存确认工程','project.json','JSON (*.json)')
            if not f:return
            Path(f).write_text(json.dumps(plan,ensure_ascii=False,indent=2)); process.start(sys.executable,[str(Path(__file__).with_name('main.py')),'render',f])
        except Exception as e: QMessageBox.warning(window,'错误',str(e))
    for title,fn in [('打开工程',load),('0.25× 预览',preview),('添加视频',lambda:add('video')),('添加音频',lambda:add('audio')),('确认并渲染',export)]:
        b=QPushButton(title); b.clicked.connect(fn); layout.addWidget(b)
    layout.addWidget(log); window.resize(800,650); window.show(); app.exec()
