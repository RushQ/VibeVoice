import pathlib,subprocess,hashlib,concurrent.futures as cf,zipfile
d=pathlib.Path('deps');d.mkdir(exist_ok=True)
items="""org.robolectric:android-all-instrumented:15-robolectric-12650502-i7
org.robolectric:nativeruntime-dist-compat:1.0.16
org.bouncycastle:bcprov-jdk18on:1.78.1
org.conscrypt:conscrypt-openjdk-uber:2.5.2
junit:junit:4.13.2
org.hamcrest:hamcrest-core:1.3
com.google.guava:guava:33.3.1-jre
com.google.guava:failureaccess:1.0.2
com.google.code.findbugs:jsr305:3.0.2
javax.inject:javax.inject:1
javax.annotation:javax.annotation-api:1.3.2
org.yaml:snakeyaml:2.3
com.google.testparameterinjector:test-parameter-injector:1.18
com.google.errorprone:error_prone_annotations:2.28.0
com.google.auto.value:auto-value-annotations:1.11.0
org.ow2.asm:asm:9.7.1
org.ow2.asm:asm-commons:9.7.1
org.ow2.asm:asm-tree:9.7.1
org.ow2.asm:asm-util:9.7.1
org.ow2.asm:asm-analysis:9.7.1
org.checkerframework:checker-qual:3.43.0
androidx.test:monitor:1.7.2
androidx.test.espresso:espresso-idling-resource:3.6.1
androidx.annotation:annotation:1.7.0
com.almworks.sqlite4java:sqlite4java:1.0.392
com.ibm.icu:icu4j:75.1
com.google.errorprone:error_prone_annotation:2.34.0
org.robolectric:robolectric:4.14.1""".split()
items+=['org.robolectric:'+a+':4.14.1' for a in 'annotations junit pluginapi resources sandbox utils utils-reflector plugins-maven-dependency-resolver shadows-framework nativeruntime shadowapi'.split()]
def fetch(s):
 g,a,v=s.split(':');base='https://dl.google.com/dl/android/maven2/' if g.startswith('androidx') else 'https://repo.maven.apache.org/maven2/'
 typ='aar' if g.startswith('androidx.test') else 'jar'
 out=d/(a+'-'+v+'.'+typ)
 url=base+g.replace('.','/')+'/'+a+'/'+v+'/'+out.name
 check=d/(out.name+'.verified')
 if not out.exists() or not zipfile.is_zipfile(out) or not check.exists() or hashlib.sha1(out.read_bytes()).hexdigest()!=check.read_text().strip():
  cmd=['curl.exe','-fsSL','--retry','2','--connect-timeout','8','--max-time','600']
  subprocess.check_call(cmd+['-o',str(out),url])
  want=subprocess.check_output(cmd+[url+'.sha1']).decode().strip().split()[0].lower()
  if hashlib.sha1(out.read_bytes()).hexdigest()!=want:raise ValueError('Invalid Maven artifact: '+out.name)
  check.write_text(want)
 if typ=='aar':(d/(a+'.jar')).write_bytes(zipfile.ZipFile(out).read('classes.jar'))
 print(out.name,out.stat().st_size,flush=True)
with cf.ThreadPoolExecutor(max_workers=6) as pool:
 fs={pool.submit(fetch,x):x for x in items}
 for f in cf.as_completed(fs):
  f.result()
