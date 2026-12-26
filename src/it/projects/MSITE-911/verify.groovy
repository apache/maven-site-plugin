
/*
 * Licensed to the Apache Software Foundation (ASF) under one
 * or more contributor license agreements.  See the NOTICE file
 * distributed with this work for additional information
 * regarding copyright ownership.  The ASF licenses this file
 * to you under the Apache License, Version 2.0 (the
 * "License"); you may not use this file except in compliance
 * with the License.  You may obtain a copy of the License at
 *
 *   http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing,
 * software distributed under the License is distributed on an
 * "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY
 * KIND, either express or implied.  See the License for the
 * specific language governing permissions and limitations
 * under the License.
 */

def archive = new File(basedir, 'target/MSITE-911-1.0-SNAPSHOT-site-resources.zip')
new java.util.zip.ZipFile(archive).withCloseable { zip ->
    def entry = zip.getEntry('resources/css/shared.css')
    assert entry
    // project.build.outputTimestamp, not the time of the file
    assert new java.text.SimpleDateFormat('yyyy-MM-dd HH:mm:ss').format(new Date(entry.time)) == '2026-01-02 03:04:06'
    assert !zip.getEntry('site.xml')
}

// a module without resources attaches nothing
assert !new File(basedir, 'consumer/target/consumer-1.0-SNAPSHOT-site-resources.zip').exists()
assert new File(basedir, 'build.log').text.contains('nothing to attach')

// the consumer renders its site with the shared resources
assert new File(basedir, 'consumer/target/site/css/shared.css').isFile()

return true
