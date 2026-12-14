package org.emusync.android;
import android.app.Activity;
import android.os.Bundle;
import android.content.Intent;
import android.net.Uri;
import android.provider.DocumentsContract;
import android.database.Cursor;
import android.widget.*;
import java.io.*;
import java.util.zip.*;
public class MainActivity extends Activity {
 Uri folder; TextView status; Button backup;
 @Override public void onCreate(Bundle b){super.onCreate(b);
 LinearLayout l=new LinearLayout(this); l.setOrientation(1); l.setPadding(32,64,32,32);
 status=new TextView(this); status.setText("EmuSync Android • Alpha\nLocal ZIP backup only. Cloud sync is not implemented.");
 l.addView(status);
 Button pick=new Button(this);pick.setText("Select game save folder");l.addView(pick);
 pick.setOnClickListener(v->startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).addFlags(67),1));
 backup=new Button(this);backup.setText("Export ZIP backup");l.addView(backup);backup.setEnabled(false);
 backup.setOnClickListener(v->startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).setType("application/zip").addCategory(Intent.CATEGORY_OPENABLE).putExtra(Intent.EXTRA_TITLE,"game-backup.zip"),2));
 String saved=getPreferences(0).getString("folder",null);if(saved!=null){folder=Uri.parse(saved);backup.setEnabled(true);status.setText("Selected: "+folder+"\nLocal backup only");}
 setContentView(l);}
 @Override protected void onActivityResult(int request,int result,Intent data){super.onActivityResult(request,result,data);if(result!=RESULT_OK||data==null||data.getData()==null)return;
 if(request==1){folder=data.getData();try{getContentResolver().takePersistableUriPermission(folder,data.getFlags() & 3);getPreferences(0).edit().putString("folder",folder.toString()).apply();backup.setEnabled(true);status.setText("Selected: "+folder);}catch(Exception e){status.setText(e.toString());}}
 if(request==2&&folder!=null){Uri source=folder,target=data.getData();backup.setEnabled(false);new Thread(()->{String msg;try(OutputStream out=getContentResolver().openOutputStream(target,"wt");ZipOutputStream zip=new ZipOutputStream(out)){walk(source,DocumentsContract.getTreeDocumentId(source),"",zip);msg="ZIP exported. Not yet EmuSync cloud compatible.";}catch(Exception e){msg="Backup failed: "+e;}String finalMsg=msg;runOnUiThread(()->{status.setText(finalMsg);backup.setEnabled(true);});}).start();}}
 void walk(Uri tree,String id,String prefix,ZipOutputStream zip)throws IOException{
 Uri children=DocumentsContract.buildChildDocumentsUriUsingTree(tree,id);
 try(Cursor c=getContentResolver().query(children,new String[]{"document_id","_display_name","mime_type"},null,null,null)){
 if(c==null)throw new IOException("Cannot read folder");
 while(c.moveToNext()){String child=c.getString(0),name=c.getString(1),mime=c.getString(2);if(name==null||name.contains("/")||name.contains("\\")||name.equals("..")||name.equals("."))throw new IOException("Unsafe filename");
 if(DocumentsContract.Document.MIME_TYPE_DIR.equals(mime)){zip.putNextEntry(new ZipEntry(prefix+name+"/"));zip.closeEntry();walk(tree,child,prefix+name+"/",zip);}
 else{zip.putNextEntry(new ZipEntry(prefix+name));try(InputStream in=getContentResolver().openInputStream(DocumentsContract.buildDocumentUriUsingTree(tree,child))){if(in==null)throw new IOException("Cannot open file");byte[] buf=new byte[65536];int n;while((n=in.read(buf))!=-1)zip.write(buf,0,n);}zip.closeEntry();}}}}
}
