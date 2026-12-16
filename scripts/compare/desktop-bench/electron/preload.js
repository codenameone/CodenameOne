const {contextBridge,ipcRenderer}=require('electron');
contextBridge.exposeInMainWorld('bench',{auto:!!process.env.BENCH,mark:n=>ipcRenderer.send('mark',n)});
