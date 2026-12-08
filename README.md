# Description

Field Type Editor is a plugin that adds a button in the form builder to allow administrators and app designers to view and change the data types of form field columns directly in the database. It supports MySQL/MariaDB, Oracle, MSSQL, and PostgreSQL. It works on Joget DX 8.2 and DX 9.0 or above (one jar for both: it carries both the javax.servlet and jakarta.servlet method signatures). 

To setup and configure this plugin, please see the [documentation](https://kb.joget.org/jw/web/userview/jdocs/docs/marketplace/field-type-editor).


# How to use

1. Install the plugin via the Joget Marketplace or by uploading the JAR file in the Admin Bar > Manage Plugins.
2. Open an app in the App Composer and navigate to any form in the Form Builder.
3. Click the **Field Type Editor** button (database icon) in the advanced tools toolbar, next to the Table Usage button.
4. The panel displays all columns for the form's database table, showing each column's current data type, whether it is used in any form, and whether it contains data.
5. Use the dropdown next to a column to select a new data type and click **Apply Changes** to execute the `ALTER TABLE` statement.
6. Columns not referenced by any form field are marked as orphaned. Use **Select Orphaned for Drop** to mark them for removal, then apply to drop them from the table.

> **Note:** Only users with the Admin or App Designer role can access this feature. Altering column types is a destructive database operation — ensure data is backed up before applying changes.

# Getting Help

JogetOSS is a community-led team for open source software related to the [Joget](https://www.joget.org) no-code/low-code application platform.
Projects under JogetOSS are community-driven and community-supported.
To obtain support, ask questions, get answers and help others, please participate in the [Community Q&A](https://answers.joget.org/).

# Contributing

This project welcomes contributions and suggestions, please open an issue or create a pull request.

Please note that all interactions fall under our [Code of Conduct](https://github.com/jogetoss/repo-template/blob/main/CODE_OF_CONDUCT.md).

# Licensing

    Licensed under the Apache License, Version 2.0 (the "License");
    you may not use this file except in compliance with the License.
    You may obtain a copy of the License at

        http://www.apache.org/licenses/LICENSE-2.0

    Unless required by applicable law or agreed to in writing, software
    distributed under the License is distributed on an "AS IS" BASIS,
    WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
    See the License for the specific language governing permissions and
    limitations under the License.

NOTE: This software may depend on other packages that may be licensed under different open source licenses.
